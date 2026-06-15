#!/usr/bin/env python3
"""
智慧水务 IoT 设备纯 Python 模拟器。

单进程多线程同时提供：
  1. 内置 MQTT Broker（替代 EMQ X，端口 1883）
  2. MQTT 无线设备发布（压力计 + 噪声记录仪）
  3. Modbus TCP 从站（电磁流量计，端口 5020）

运行方式（在 IOT-Simulate 目录）：
  uv run python iot_sim.py
  或
  .venv\\Scripts\\python.exe iot_sim.py

联调顺序：
  1. 本脚本 → 2. Java 后端 → 3. Vue 前端看板
"""

from __future__ import annotations

import base64
import json
import logging
import os
import random
import signal
import sys
import threading
import time
from datetime import datetime

import paho.mqtt.client as mqtt
from pymodbus.server import StartTcpServer
from pymodbus.simulator import DataType, SimData, SimDevice

from mqtt_broker import MinimalMqttBroker
from sim_config import (
    DATETIME_PATTERN,
    FLOW_MAX,
    FLOW_MIN,
    MODBUS_DEVICES,
    MODBUS_FLOW_SCALE,
    MODBUS_HOST,
    MODBUS_PORT,
    MODBUS_PRESS_SCALE,
    MQTT_DEVICES,
    MQTT_HOST,
    MQTT_PORT,
    MQTT_TOPIC_PREFIX,
    MQTT_TOPIC_SUFFIX,
    NOISE_DB_MAX,
    NOISE_DB_MIN,
    NOISE_FREQ_MAX,
    NOISE_FREQ_MIN,
    PRESS_MAX,
    PRESS_MIN,
    PROTOCOL_VERSION,
    PUBLISH_INTERVAL_SEC,
)

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
    datefmt="%H:%M:%S",
)
logger = logging.getLogger("iot_sim")

# 全局停止标志
_STOP = threading.Event()

# unit_id -> (flow_raw, press_raw)；由刷新线程写入，SimDevice.action 在每次读请求时同步到运行时寄存器
_register_cache: dict[int, tuple[int, int]] = {}


# ── 数据生成 ────────────────────────────────────────────────


def _now_str() -> str:
    return datetime.now().strftime(DATETIME_PATTERN)


def _clamp(value: float, low: float, high: float) -> float:
    return max(low, min(high, value))


def _gen_pressure() -> float:
    """生成合规压力值（MPa，0~1.6）。"""
    base = random.uniform(0.30, 0.55)
    return round(_clamp(base + random.uniform(-0.05, 0.05), PRESS_MIN, PRESS_MAX), 3)


def _gen_flow() -> float:
    """生成合规流量值（m³/h，0~500）。"""
    base = random.uniform(40.0, 180.0)
    return round(_clamp(base + random.uniform(-15.0, 15.0), FLOW_MIN, FLOW_MAX), 2)


def _gen_noise() -> tuple[float, float, bytes]:
    """生成合规噪声频率/分贝及原始二进制采样。"""
    freq = round(random.uniform(80.0, 350.0), 1)
    freq = _clamp(freq, NOISE_FREQ_MIN, NOISE_FREQ_MAX)
    db = round(random.uniform(35.0, 72.0), 1)
    db = _clamp(db, NOISE_DB_MIN, NOISE_DB_MAX)
    raw = bytes([random.randint(0, 255) for _ in range(16)])
    return freq, db, raw


def _build_pressure_payload() -> str:
    payload = {
        "version": PROTOCOL_VERSION,
        "collectTime": _now_str(),
        "pressValue": _gen_pressure(),
    }
    return json.dumps(payload, ensure_ascii=False)


def _build_noise_payload() -> str:
    freq, db, raw = _gen_noise()
    payload = {
        "version": PROTOCOL_VERSION,
        "collectTime": _now_str(),
        "noiseFreq": freq,
        "noiseDb": db,
        "rawBinary": base64.b64encode(raw).decode("ascii"),
    }
    return json.dumps(payload, ensure_ascii=False)


# ── MQTT 发布线程 ─────────────────────────────────────────────


def _create_mqtt_publisher(client_id: str) -> mqtt.Client:
    """创建并连接至本地 Broker 的 MQTT 发布客户端。"""
    client = mqtt.Client(
        callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
        client_id=client_id,
        protocol=mqtt.MQTTv311,
    )

    def on_connect(client, userdata, flags, reason_code, properties=None):
        if reason_code == 0:
            logger.info("MQTT 发布端已连接 Broker: clientId=%s", client_id)
        else:
            logger.error("MQTT 发布端连接失败: clientId=%s, rc=%s", client_id, reason_code)

    client.on_connect = on_connect
    client.connect(MQTT_HOST, MQTT_PORT, keepalive=30)
    client.loop_start()
    return client


def _mqtt_publisher_loop(spec_mqtt_client_id: str, device_type: str, label: str) -> None:
    """单个 MQTT 设备的周期性遥测发布循环。"""
    publisher_id = f"{spec_mqtt_client_id}-pub"
    client = _create_mqtt_publisher(publisher_id)
    topic = f"{MQTT_TOPIC_PREFIX}{spec_mqtt_client_id}{MQTT_TOPIC_SUFFIX}"

    logger.info("MQTT 发布线程已启动: %s (%s)", label, topic)

    while not _STOP.is_set():
        try:
            if device_type == "pressure":
                payload = _build_pressure_payload()
            else:
                payload = _build_noise_payload()
            client.publish(topic, payload, qos=0)
            logger.info("[%s] 已发布 → %s", label, payload)
        except Exception as exc:
            logger.warning("MQTT 发布异常 (%s): %s", label, exc)
        _STOP.wait(PUBLISH_INTERVAL_SEC)

    client.loop_stop()
    client.disconnect()
    logger.info("MQTT 发布线程已停止: %s", label)


# ── Modbus TCP 从站 ───────────────────────────────────────────


def _make_register_action(unit_id: int):
    """pymodbus SimRuntime 在启动时会复制 SimData.values，原地修改 values 不会反映到读请求。

    须在 action 回调里把 _register_cache 写入 current_registers（运行时寄存器列表）。
    """

    async def _action(
        _function_code: int,
        _start_address: int,
        _address: int,
        _count: int,
        current_registers: list[int],
        set_values: list[int] | list[bool] | None,
    ):
        if set_values is not None:
            return None
        flow_raw, press_raw = _register_cache.get(unit_id, (0, 0))
        if len(current_registers) >= 1:
            current_registers[0] = flow_raw
        if len(current_registers) >= 2:
            current_registers[1] = press_raw
        return None

    return _action


def _init_modbus_devices() -> list[SimDevice]:
    """为每个 Modbus 从站单元创建 SimDevice（HR[0]=流量, HR[1]=压力）。"""
    devices: list[SimDevice] = []
    for spec in MODBUS_DEVICES:
        # UINT16：流量 raw 最大 500×100=50000，须用无符号 16 位（REGISTERS 为有符号 int16 会溢出崩溃）
        simdata = SimData(address=0, count=2, values=[0, 0], datatype=DataType.UINT16)
        _register_cache[spec.unit_id] = (0, 0)
        devices.append(
            SimDevice(
                id=spec.unit_id,
                simdata=[simdata],
                action=_make_register_action(spec.unit_id),
            )
        )
        logger.info("Modbus 从站已注册: unitId=%d, %s", spec.unit_id, spec.label)
    return devices


def _modbus_register_updater() -> None:
    """周期性刷新 Modbus 保持寄存器，按分区生成物理合理的流量值。

    每个分区 3 台设备顺序为 [进水表, 末梢表A, 末梢表B]。
    进水量 = 末梢A + 末梢B + 漏损（5~20%），保证产销差率在正常范围 5~20%。
    """
    logger.info("Modbus 寄存器刷新线程已启动，周期=%ds", PUBLISH_INTERVAL_SEC)

    while not _STOP.is_set():
        # MODBUS_DEVICES 每 3 台为一个分区：[IN, TA, TB]
        for i in range(0, len(MODBUS_DEVICES), 3):
            zone_specs = MODBUS_DEVICES[i : i + 3]
            if len(zone_specs) < 3:
                break

            in_spec, ta_spec, tb_spec = zone_specs

            ta_flow = _gen_flow()
            tb_flow = _gen_flow()
            leakage_rate = random.uniform(0.05, 0.20)
            in_flow = _clamp(
                round((ta_flow + tb_flow) / (1.0 - leakage_rate), 2),
                FLOW_MIN,
                FLOW_MAX,
            )

            for spec, flow in ((in_spec, in_flow), (ta_spec, ta_flow), (tb_spec, tb_flow)):
                press = _gen_pressure()
                flow_raw = int(round(flow * MODBUS_FLOW_SCALE))
                press_raw = int(round(press * MODBUS_PRESS_SCALE))
                _register_cache[spec.unit_id] = (flow_raw, press_raw)
                logger.info(
                    "[%s] 寄存器更新 unitId=%d flow=%.2f press=%.3f (raw=%d,%d)",
                    spec.label, spec.unit_id, flow, press, flow_raw, press_raw,
                )

        _STOP.wait(PUBLISH_INTERVAL_SEC)

    logger.info("Modbus 寄存器刷新线程已停止")


def _run_modbus_server(devices: list[SimDevice]) -> None:
    """在独立线程中启动 Modbus TCP 从站（阻塞调用）。"""
    logger.info("Modbus TCP 从站启动: %s:%d", MODBUS_HOST, MODBUS_PORT)
    try:
        StartTcpServer(context=devices, address=(MODBUS_HOST, MODBUS_PORT))
    except Exception as exc:
        if not _STOP.is_set():
            logger.error("Modbus TCP 从站异常退出: %s", exc)


# ── 主入口 ────────────────────────────────────────────────────


def _install_signal_handlers() -> None:
    def _handler(signum, frame):
        logger.info("收到退出信号 (%s)，正在关闭...", signum)
        _STOP.set()

    signal.signal(signal.SIGINT, _handler)
    if hasattr(signal, "SIGTERM"):
        signal.signal(signal.SIGTERM, _handler)


def main() -> None:
    _install_signal_handlers()

    print("=" * 60)
    print("  智慧水务 IoT 纯 Python 模拟器")
    print(f"  MQTT Broker : {MQTT_HOST}:{MQTT_PORT}")
    print(f"  Modbus TCP  : {MODBUS_HOST}:{MODBUS_PORT}")
    print(f"  发布周期    : {PUBLISH_INTERVAL_SEC}s")
    print("  按 Ctrl+C 停止")
    print("=" * 60)

    # 1. 启动内置 MQTT Broker
    broker = MinimalMqttBroker(MQTT_HOST, MQTT_PORT)
    broker.start()
    time.sleep(0.5)

    # 2. 启动 Modbus TCP 从站 + 寄存器刷新
    modbus_devices = _init_modbus_devices()
    threading.Thread(
        target=_run_modbus_server,
        args=(modbus_devices,),
        name="modbus-tcp-server",
        daemon=True,
    ).start()
    threading.Thread(target=_modbus_register_updater, name="modbus-updater", daemon=True).start()

    # 3. 启动 MQTT 无线设备发布线程
    mqtt_threads: list[threading.Thread] = []
    for spec in MQTT_DEVICES:
        t = threading.Thread(
            target=_mqtt_publisher_loop,
            args=(spec.mqtt_client_id, spec.device_type, spec.label),
            name=f"mqtt-{spec.mqtt_client_id}",
            daemon=True,
        )
        t.start()
        mqtt_threads.append(t)

    logger.info("所有模拟线程已启动，等待数据上报...")

    try:
        while not _STOP.is_set():
            time.sleep(0.5)
    finally:
        _STOP.set()
        broker.stop()
        logger.info("IoT 模拟器已退出")


if __name__ == "__main__":
    # 确保从脚本所在目录加载本地模块
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    main()
