# 智慧水务 IoT 纯 Python 模拟器

不依赖 EMQ X、MQTTX、虚拟串口、Modbus Slave 等外部软件，仅使用 `paho-mqtt` + `pymodbus`。

## 模拟规模

| 项目 | 数量 |
|------|------|
| DMA 分区 | 3（东城 / 西城 / 南城） |
| 设备总数 | 18 |
| Modbus 电磁流量计 | 9（每分区：进水表 + 2 末梢表） |
| MQTT 压力计 | 6（每分区 2 台） |
| MQTT 噪声仪 | 3（每分区 1 台） |

设备 ID 与名称示例：`DC01-IN` / `东城-进水表`，与 Java `IotDemoSeedCatalog` 严格对齐。

## 端口

| 组件 | 端口 |
|------|------|
| 内置 MQTT Broker | 1883 |
| Modbus TCP 从站 | 5020 |

## 运行

```powershell
cd IOT-Simulate
uv run python iot_sim.py
```

或使用虚拟环境：

```powershell
.venv\Scripts\python.exe iot_sim.py
```

## 联调顺序

1. 运行本脚本
2. 启动 Java 后端（`mvn spring-boot:run`）
3. 启动 Vue 前端，在系统首页选择设备查看时序曲线

## 配置文件

- `sim_config.py` — 设备清单与协议常量（修改后需同步 Java `IotDemoSeedCatalog` 与 `application-dev.yml`）
