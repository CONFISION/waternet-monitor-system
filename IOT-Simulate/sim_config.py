"""
IoT 模拟器共享配置（与 Java IotDemoSeedCatalog / application-dev.yml 严格对齐）。

3 个 DMA 分区 × 6 台设备 = 18 台（9 Modbus 流量计 + 6 MQTT 压力计 + 3 MQTT 噪声仪）
"""

from __future__ import annotations

from dataclasses import dataclass

# ── 网络端口 ────────────────────────────────────────────────
MQTT_HOST = "127.0.0.1"
MQTT_PORT = 1883
MODBUS_HOST = "127.0.0.1"
MODBUS_PORT = 5020

# ── 协议常量（对齐 Java IotMessageProtocol） ────────────────
PROTOCOL_VERSION = "1.0"
DATETIME_PATTERN = "%Y-%m-%d %H:%M:%S"
MQTT_TOPIC_PREFIX = "waternet/device/"
MQTT_TOPIC_SUFFIX = "/telemetry"

MODBUS_FLOW_SCALE = 100
MODBUS_PRESS_SCALE = 1000

# ── 值域（对齐 PostgreSQL CHECK 约束） ─────────────────────
FLOW_MIN, FLOW_MAX = 0.0, 500.0
PRESS_MIN, PRESS_MAX = 0.0, 1.6
NOISE_FREQ_MIN, NOISE_FREQ_MAX = 20.0, 2000.0
NOISE_DB_MIN, NOISE_DB_MAX = 20.0, 95.0

PUBLISH_INTERVAL_SEC = 5


@dataclass(frozen=True)
class MqttDeviceSpec:
    mqtt_client_id: str
    device_type: str  # pressure | noise
    label: str


@dataclass(frozen=True)
class ModbusDeviceSpec:
    unit_id: int
    device_id: str
    label: str


def _build_demo_devices() -> tuple[tuple[MqttDeviceSpec, ...], tuple[ModbusDeviceSpec, ...]]:
    """与 Java IotDemoSeedCatalog 保持一致的 18 台演示设备。"""
    mqtt: list[MqttDeviceSpec] = []
    modbus: list[ModbusDeviceSpec] = []

    # (分区名, 设备ID前缀, MQTT前缀, Modbus起始单元号)
    zones = (
        ("东城", "DC01", "dc01", 1),
        ("西城", "XC02", "xc02", 4),
        ("南城", "NC03", "nc03", 7),
    )

    for zone_name, id_prefix, mqtt_prefix, modbus_base in zones:
        modbus.extend([
            ModbusDeviceSpec(modbus_base,     f"{id_prefix}-IN", f"{zone_name}-进水表"),
            ModbusDeviceSpec(modbus_base + 1, f"{id_prefix}-TA", f"{zone_name}-末梢表A"),
            ModbusDeviceSpec(modbus_base + 2, f"{id_prefix}-TB", f"{zone_name}-末梢表B"),
        ])
        mqtt.extend([
            MqttDeviceSpec(f"{mqtt_prefix}-pr-a",  "pressure", f"{zone_name}-压力A"),
            MqttDeviceSpec(f"{mqtt_prefix}-pr-b",  "pressure", f"{zone_name}-压力B"),
            MqttDeviceSpec(f"{mqtt_prefix}-noise", "noise",    f"{zone_name}-噪声仪"),
        ])

    return tuple(mqtt), tuple(modbus)


MQTT_DEVICES, MODBUS_DEVICES = _build_demo_devices()
