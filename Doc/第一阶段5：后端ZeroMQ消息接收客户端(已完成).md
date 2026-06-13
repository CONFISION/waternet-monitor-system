# **第一阶段5：后端 ZeroMQ 消息接收客户端 — 已完成，项目可正常编译**

---

## 模块结构

```
zeromq/
├── package-info.java
├── config/
│   ├── ZeroMqProperties.java           # host/port/topic/去重/预警窗口配置
│   └── DashboardWebSocketConfig.java   # 看板 WebSocket 端点注册
├── listener/
│   └── ZeroMqSubscriber.java           # SUB 套接字、监听线程、重连与分发
├── handler/
│   ├── ZmqMessageHandler.java          # 主题处理器接口
│   ├── FlowAggHandler.java             # C++ FLOW_AGG 消息处理
│   └── AiAlarmHandler.java             # Python AI_ALARM 消息处理
├── service/
│   ├── ZmqMessageValidationService.java # 通用字段与值域校验
│   ├── MsgIdDedupService.java          # msgId 去重（内存 TTL）
│   ├── RepairOrderCreateService.java   # AI 预警 → repair_order 工单
│   ├── RealtimeDashboardService.java   # 看板内存缓存 + WebSocket 推送
│   └── ZeroMqStatusService.java        # 连接状态寄存器
├── controller/
│   └── ZeroMqController.java           # 状态/看板 HTTP 查询（选做）
├── websocket/
│   └── DashboardWebSocketHandler.java  # /ws/dashboard 推送
├── dto/
│   ├── message/
│   │   ├── FlowAggMessage.java         # C++ 消息体 v1.0
│   │   └── AiAlarmMessage.java         # Python 消息体 v1.0
│   └── response/
│       ├── ZeroMqStatusResponse.java
│       └── DashboardSnapshotResponse.java
├── enums/
│   ├── ZmqMessageSource.java
│   ├── FlowAbnormalType.java
│   ├── LeakEvidenceType.java
│   └── LeakLevel.java
├── protocol/
│   └── ZmqMessageProtocol.java         # 跨语言 JSON 协议 v1.0 常量
└── util/
    └── ZmqJsonCodec.java               # 统一 JSON 编解码
```

**其他新增/改动文件：**

| 文件 | 类型 | 说明 |
| ---- | ---- | ---- |
| `application-dev.yml` | 改动 | 完善 `waternet.zmq` 通信配置 |
| `pom.xml` | 改动 | 移除未使用的 `protobuf-java`；跨语言通信用 JSON |
| `config/SecurityConfig.java` | 改动 | 放行 `/ws/**` WebSocket 端点 |
| `auth/config/AuthDataInitializer.java` | 改动 | 新增 ZeroMQ 状态/看板 API 权限 |

---

## 跨语言读写权限（严格执行）

| 模块 | 写入权限 | 本模块行为 |
| ---- | ---- | ---- |
| C++ | `device_flow_press` 时序表入库 + 发布 FLOW_AGG | Java **只订阅**，不入库时序表 |
| Python | 发布 AI_ALARM 预警 | Java 消费预警，写入 `repair_order` 工单 |
| Java | `repair_order` 业务表、看板内存缓存 | **禁止**写入 `device_flow_press` / `device_noise_data` |

---

## 改进版跨语言 JSON 约定（v1.0）

相比需求文档初版，补充 `version`/`source`、压力维度、聚合窗口、异常类型、AI 置信度与证据类型，与数据库字段及 DMA/设备模型对齐。

### C++ 主题 `FLOW_AGG`

```json
{
  "version": "1.0",
  "msgId": "550e8400-e29b-41d4-a716-446655440000",
  "source": "CPP",
  "deviceId": "设备UUID",
  "zoneId": 1,
  "deviceType": 1,
  "aggWindowSec": 300,
  "avgFlow": 100.20,
  "maxFlow": 125.50,
  "avgPress": 0.45,
  "minPress": 0.38,
  "maxPress": 0.52,
  "signalType": "FLOW_PRESS_AGG",
  "abnormalType": "NONE",
  "isAbnormal": false,
  "collectTime": "2026-06-13 10:20:00",
  "dataSource": 1
}
```

| 字段 | 说明 | 数据库对齐 |
| ---- | ---- | ---- |
| deviceId / zoneId | 设备与分区 | `pipe_device` / `dma_zone` |
| deviceType | 1~4 设备类型 | `pipe_device.device_type` |
| avgFlow / maxFlow | 聚合流量 m³/h，0~500 | `device_flow_press.flow_value` 值域 |
| avgPress / minPress / maxPress | 聚合压力 MPa，0~1.6 | `device_flow_press.press_value` 值域 |
| abnormalType | NONE / PRESS_LOW / PRESS_HIGH / FLOW_SPIKE / FLOW_PRESS | 看板预警分类 |
| collectTime | 聚合代表时刻 | 对齐 `collect_time` 语义 |
| dataSource | 数据来源编码 | `device_flow_press.data_source` |

### Python 主题 `AI_ALARM`

```json
{
  "version": "1.0",
  "msgId": "660e8400-e29b-41d4-a716-446655440001",
  "source": "PYTHON",
  "zoneId": 1,
  "deviceId": "设备UUID",
  "leakLevel": 2,
  "leakLocation": "DMA-01 东侧主干道",
  "alarmTime": "2026-06-10 09:30:00",
  "alarmDesc": "夜间流量超标，疑似暗漏",
  "confidence": 0.87,
  "evidenceType": "NIGHT_FLOW",
  "suggestAction": "建议现场复核并缩小测漏范围"
}
```

| 字段 | 说明 | 数据库对齐 |
| ---- | ---- | ---- |
| leakLevel | 1=一般 2=较重 3=严重 | `repair_order.leak_level` |
| leakLocation | 漏损位置 | `repair_order.leak_location` |
| alarmTime | 预警时间 | 工单 `create_time` 参考 |
| evidenceType | NIGHT_FLOW / NOISE / COMBINED | 与 DMA 夜间流量、声波模块对应 |
| confidence | AI 置信度 0~1 | 前端展示，不入库 |

---

## HTTP / WebSocket 接口

| 方法 | 路径 | 功能 | 权限码 |
| ---- | ---- | ---- | ---- |
| GET | `/api/zmq/status` | ZeroMQ 连接状态、主题、消息计数 | `api:zmq:status`（管理员） |
| GET | `/api/zmq/dashboard` | 看板内存快照（轮询兜底） | `api:zmq:dashboard`（普通用户可读） |
| GET | `/api/zmq/metrics` | WebSocket 连接数与缓存规模 | `api:zmq:status` |
| WS | `/ws/dashboard` | 看板实时 JSON 推送 | 无需 JWT（演示环境放行） |

---

## 核心业务规则

### 通用消息校验（所有主题）
1. 空报文直接丢弃
2. 非标准 JSON 解析失败则丢弃
3. `msgId` 必填；30 分钟内重复 msgId 去重丢弃
4. `version` 须为 `1.0`；`source` 须与主题匹配（CPP / PYTHON）
5. `deviceId`、`zoneId` 须在库中存在且归属一致

### C++ FLOW_AGG 处理
- 正常数据：更新看板内存缓存，WebSocket 推送
- 异常数据（`isAbnormal=true`）：追加预警事件至看板
- **不写入** `device_flow_press`（C++ 负责时序入库）

### Python AI_ALARM 处理
- `leakLevel` 值域 1~3
- **5 分钟内**同一设备已有待处理/处理中工单 → 跳过新建，仅日志 + 看板
- 首次合法预警 → 自动插入 `repair_order`，`order_status=0`（待处理）
- 推送看板预警面板

### 稳定性
- 套接字断连 → 定时重连（默认 5s）
- 监听线程崩溃 → 自动重启（默认 3s 间隔）
- 项目关闭 → `@PreDestroy` 优雅释放 ZMQ 资源

---

## YAML 配置（application-dev.yml）

```yaml
waternet:
  zmq:
    enabled: true
    connect-address: tcp://127.0.0.1:5555
    reconnect-interval-ms: 5000
    recv-timeout-ms: 1000
    thread-restart-delay-ms: 3000
    topic:
      cpp-flow-agg: FLOW_AGG
      python-ai-alarm: AI_ALARM
    dedup:
      msg-id-cache-minutes: 30
    alarm:
      duplicate-window-minutes: 5
```

---

## 调用与联调示例

```markdown
# 查询 ZeroMQ 连接状态（管理员）
GET /api/zmq/status
Authorization: Bearer <token>

# 轮询看板快照
GET /api/zmq/dashboard
Authorization: Bearer <token>

# WebSocket 订阅看板
ws://127.0.0.1:8080/ws/dashboard
```

### 联调启动顺序（必守）
1. **先启动 Java**（SUB 订阅端绑定 connect）
2. 再启动 C++ / Python（PUB 发布端 bind `tcp://127.0.0.1:5555`）
3. 三方 `host`、`port`、`topic` 名称必须完全一致

### C++ 发布示例（伪代码）
```python
socket.send_string("FLOW_AGG", zmq.SNDMORE)
socket.send_string('{"version":"1.0","msgId":"...","source":"CPP",...}')
```

---

## 注意事项

1. **Java 仅订阅不发送**：本阶段不实现 Java 向 C++/Python 主动发消息；跨语言载荷为 **UTF-8 JSON**，已移除 `protobuf-java` 依赖。
2. **时序表边界**：任何情况下 Java  handler 均不调用 `DeviceFlowPressMapper.insert`。
3. **权限初始化**：若 RBAC 已初始化，需手动补充 `api:zmq:status` / `api:zmq:dashboard`，或清空角色表后重启。
4. **消息不持久化**：看板数据仅存内存，重启后清空；工单写入 `repair_order` 表持久保留。
5. **WebSocket 演示**：`/ws/dashboard` 已放行 Security，生产环境建议增加 Token 校验。

---

## 工单查询 REST API（联调补充）

Python 推送 `AI_ALARM` 后，可通过以下接口验证工单是否入库及重复抑制是否生效：

| 方法 | 路径 | 功能 | 权限码 |
| ---- | ---- | ---- | ---- |
| GET | `/api/order/page` | 分页查询（支持 deviceId / orderStatus / leakLevel 筛选） | `api:order:page` |
| GET | `/api/order/statistics` | 各状态工单数量统计 | `api:order:statistics` |
| GET | `/api/order/device/{deviceId}` | 按设备查最近 50 条工单 | `api:order:device-list` |
| GET | `/api/order/{orderId}` | 工单详情（联查设备/分区） | `api:order:view` |

```markdown
# 联调：查看待处理工单
GET /api/order/page?orderStatus=0&page=1&size=10
Authorization: Bearer <token>

# 联调：验证同一设备 5 分钟内是否重复建单
GET /api/order/device/{deviceId}
Authorization: Bearer <token>

# 联调：查看工单概览
GET /api/order/statistics
Authorization: Bearer <token>
```

---

## 第一阶段 Java 后端完成状态

| 序号 | 模块 | 状态 |
| ---- | ---- | ---- |
| 1 | 用户权限、登录鉴权 | ✅ |
| 2 | 管网设备 CRUD | ✅ |
| 3 | DMA 漏损统计 | ✅ |
| 4 | 压力调度参数配置 | ✅ |
| 5 | ZeroMQ 消息接收客户端 | ✅ |

**第一阶段 Java 后端主体编码全部完成。**
