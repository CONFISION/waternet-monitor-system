# 智慧水务供水管网系统（WaterNet）

面向**单机部署、内网演示**场景的供水管网漏损监测与智能调度系统。以 **Java Spring Boot** 为业务中枢，**Vue 3** 为可视化前端，**PostgreSQL + PostGIS + TimescaleDB** 为数据底座，通过 **ZeroMQ** 对接 **C++ 实时计算引擎**与 **Python AI 研判模块**，实现从物联网采集、水力仿真、漏损研判到爆管应急推演的完整闭环。

> **架构原则**：不依赖 Nginx 反向代理。Spring Boot 内置 Web 容器对外提供 REST / WebSocket；前端开发环境通过 Vite 代理联调；物联网接入与跨语言通信独立进程运行，部署轻量、演示便捷。

---

## 目录

- [项目状态](#项目状态)
- [核心功能](#核心功能)
- [系统架构](#系统架构)
- [数据流与业务闭环](#数据流与业务闭环)
- [技术栈](#技术栈)
- [项目结构](#项目结构)
- [环境要求](#环境要求)
- [数据库初始化](#数据库初始化)
- [配置说明](#配置说明)
- [快速启动](#快速启动)
- [服务端口一览](#服务端口一览)
- [演示账号与权限](#演示账号与权限)
- [演示设备清单](#演示设备清单)
- [子模块说明](#子模块说明)
- [REST API 总览](#rest-api-总览)
- [ZeroMQ 跨语言协议](#zeromq-跨语言协议)
- [IoT 数据接入协议](#iot-数据接入协议)
- [应急调度（爆管关阀）](#应急调度爆管关阀)
- [前端页面与路由](#前端页面与路由)
- [生产构建与部署](#生产构建与部署)
- [常见问题排查](#常见问题排查)
- [开发阶段与文档](#开发阶段与文档)
- [安全与生产注意事项](#安全与生产注意事项)

---

## 项目状态

| 阶段 | 内容 | 状态 |
|------|------|------|
| 前置 | 需求定稿、三层架构、数据库建表、MyBatis-Plus 实体生成 | ✅ 已完成 |
| 第一阶段 | Java 后端：鉴权、设备 CRUD、DMA 统计、压力配置、ZeroMQ 客户端 | ✅ 已完成 |
| 第二阶段 | Vue 前端：登录/RBAC、GIS、实时看板、工单、台账 | ✅ 已完成 |
| 第三阶段 | IoT 接入：MQTT、Modbus TCP、WebSocket 推送、异构入库 | ✅ 已完成 |
| 第四阶段 1 | C++ 实时计算：噪声降噪、水力平差、EPANET、ZeroMQ 推送 | ✅ 已完成 |
| 第四阶段 2 | Python AI：Deepseek 研判、异常检测、AI_ALARM 推送 | ✅ 已完成 |
| 第四阶段 3 | 应急调度：爆管关阀、停水范围推演、GIS 态势联动 | ✅ 已完成 |
| 收尾 | 注释整理、打包演示、答辩材料 | ✅ 已完成 |

详细分阶段任务见 [TODO.md](./TODO.md)。

---

## 核心功能

| 领域 | 能力 |
|------|------|
| **身份与权限** | JWT 双 Token（Access + Refresh）、RBAC 菜单/按钮/API 三级权限、登录失败锁定、Token 黑名单、登录日志 |
| **管网资产** | 设备台账 CRUD、MQTT 标识唯一校验、按 DMA 分区查询、设备状态与统计 |
| **DMA 漏损分析** | 夜间最小流量统计、产销差计算、可配置统计时段与风险阈值、趋势查询 |
| **压力调度** | 全局/分区压力参数 YAML 持久化、启用状态切换、一键重置 |
| **物联网接入** | MQTT 无线设备订阅、Modbus TCP 有线设备轮询、异构数据标准化入库 TimescaleDB |
| **实时看板** | WebSocket 推送 + HTTP 时序曲线降级、流量/压力双轴图表、异常预警 |
| **C++ 算力** | 声波噪声降噪、Hardy-Cross 水力平差、EPANET 2.2 仿真（可选）、FLOW_AGG 聚合推送 |
| **AI 研判** | Deepseek API 结构化研判、IsolationForest 异常预筛、规则引擎兜底、自动生成抢修工单 |
| **应急调度** | 爆管管段指定关阀推演、停水范围计算、受影响设备标注、C++ 异常自动触发、GIS 态势图层 |
| **GIS 一张图** | OpenLayers 底图、设备点位、漏损热力图、声波漏点、爆管/停水态势叠加 |

---

## 系统架构

```mermaid
flowchart TB
    subgraph Frontend["Vue 3 前端 :5173"]
        UI[页面 / GIS / 看板]
    end

    subgraph Backend["Java Spring Boot :8081"]
        API[REST API]
        WS[WebSocket 看板]
        AUTH[JWT + RBAC]
        IOT_SVC[IoT 接入服务]
        ZMQ_SUB[ZeroMQ 订阅]
        EMG[应急调度]
    end

    subgraph Data["PostgreSQL :5432"]
        PG[(业务表 + PostGIS)]
        TS[(TimescaleDB 时序)]
    end

    subgraph IoT["IOT-Simulate"]
        MQTT_B[MQTT Broker :1883]
        MODBUS[Modbus TCP :5020]
    end

    subgraph Compute["跨语言算力"]
        CPP[C++ 引擎 :5555 PUB]
        PY[Python AI :5556 PUB]
    end

    UI -->|HTTP /api| API
    UI -->|WS /ws/dashboard| WS
    API --> AUTH
    API --> PG
    IOT_SVC -->|订阅| MQTT_B
    IOT_SVC -->|轮询| MODBUS
    IOT_SVC --> TS
    CPP -->|FLOW_AGG| ZMQ_SUB
    PY -->|AI_ALARM| ZMQ_SUB
    CPP -->|读取| PG
    ZMQ_SUB --> WS
    ZMQ_SUB --> EMG
    EMG --> PG
```

### 三层数据模型

| 层级 | 代表表 | 说明 |
|------|--------|------|
| **应用层** | `sys_user`、`repair_order`、鉴权相关表 | 用户、工单、会话 |
| **分析层** | `dma_zone`、`pipe_device`、`pipe_topology`、DMA 统计表 | 分区、资产、拓扑、聚合指标 |
| **采集层** | `device_flow_press`、`device_noise_data` | 原始时序（TimescaleDB 超表，自动保留策略） |

---

## 数据流与业务闭环

```mermaid
sequenceDiagram
    participant Sim as IoT 模拟器
    participant Java as Java 后端
    participant DB as PostgreSQL
    participant CPP as C++ 引擎
    participant PY as Python AI
    participant Vue as Vue 前端

    Sim->>Java: MQTT 压力/噪声 + Modbus 流量
    Java->>DB: 标准化写入时序表
    Java->>Vue: WebSocket 实时推送

    CPP->>DB: 读取噪声/拓扑/设备
    CPP->>Java: ZMQ FLOW_AGG（聚合流量压力）
    Java->>Vue: 看板预警 + 异常检测
    Java->>Java: C++ 异常 → 自动爆管推演（可选）

    PY->>Java: 订阅 FLOW_AGG
    PY->>PY: 规则 + ML + Deepseek 研判
    PY->>Java: ZMQ AI_ALARM
    Java->>DB: 自动生成抢修工单
    Java->>Vue: 预警推送
```

---

## 技术栈

| 模块 | 技术 | 版本/说明 |
|------|------|-----------|
| **后端运行时** | Java (LTS) | 25 |
| **后端框架** | Spring Boot | 3.5.11 |
| **ORM** | MyBatis-Plus | 3.5.9 |
| **安全** | Spring Security + JWT (jjwt) | 0.12.6 |
| **消息** | JeroMQ | 0.6.0 |
| **IoT** | Eclipse Paho (MQTT)、j2mod (Modbus TCP) | — |
| **前端** | Vue 3 + TypeScript + Vite | Vue 3.5 / Vite 8 |
| **UI** | Element Plus + ECharts + OpenLayers | — |
| **状态管理** | Pinia + Vue Router | — |
| **数据库** | PostgreSQL | 18+ |
| **空间扩展** | PostGIS | 管网拓扑 `geometry` |
| **时序扩展** | TimescaleDB | 超表 + 90/30 天保留策略 |
| **IoT 模拟** | Python 3.12、paho-mqtt、pymodbus | uv 管理依赖 |
| **AI 模块** | Python 3.12、httpx、pyzmq、scikit-learn | Deepseek API |
| **C++ 引擎** | C++23、CMake、ZeroMQ、libpqxx | MinGW + vcpkg；EPANET 2.2 可选 |

> Spring Boot 需 **3.5+** 才支持 JDK 25。若使用 3.2.x 会出现 `Unsupported class file major version 69` 启动失败。

---

## 项目结构

```
SourcesCode/
├── java-backend/                 # Spring Boot 后端（核心服务）
│   ├── src/main/java/com/waternet/backend/
│   │   ├── auth/                 # JWT 登录、RBAC、用户/角色/日志
│   │   ├── device/               # 管网设备台账 CRUD
│   │   ├── dma/                  # DMA 夜间流量、产销差统计
│   │   ├── pressure/             # 压力调度参数（YAML）
│   │   ├── iot/                  # MQTT + Modbus + 时序入库
│   │   ├── zeromq/               # ZMQ 订阅、看板、工单生成
│   │   ├── emergency/            # 爆管关阀、停水推演
│   │   ├── gis/                  # GIS 概览、漏损点位
│   │   ├── order/                # 抢修工单
│   │   └── config/               # Security、全局配置
│   └── src/main/resources/
│       ├── application.yml
│       └── application-dev.yml
│
├── vue-frontend/                 # Vue 3 前端 SPA
│   └── src/
│       ├── api/                  # REST 封装
│       ├── views/                # 页面视图
│       ├── components/gis/       # OpenLayers 地图组件
│       ├── components/monitor/   # 时序看板图表
│       ├── stores/               # Pinia 状态
│       └── router/               # 动态路由 + 守卫
│
├── IOT-Simulate/                 # Python IoT 设备模拟器
│   ├── iot_sim.py                # 主入口（内置 MQTT Broker + Modbus 从站）
│   └── sim_config.py             # 18 台演示设备清单
│
├── cpp-engine/                   # C++ 实时计算引擎
│   ├── include/                  # 降噪、水力、EPANET、ZMQ、PG 读取
│   ├── src/                      # 实现与 main.cpp
│   ├── config/engine.env         # 运行时配置
│   └── epanet/                   # EPANET 2.2 头文件与 DLL
│
├── ai-python/                    # Python AI 研判模块
│   ├── waternet_ai/              # Deepseek、研判流水线、ZMQ
│   ├── config/ai.env             # 运行时配置
│   ├── apikey.env.example        # API Key 模板
│   └── main.py                   # 主入口
│
├── scripts/
│   └── stack-common.ps1          # 一键启停公共定义
│
├── start-all.bat / start-all.ps1 # 一键启动全栈
├── stop-all.bat / stop-all.ps1   # 一键停止全栈
│
├── rebuild_database.sql          # 数据库一键重建（推荐）
├── create_base.sql               # 历史增量脚本
├── auth_schema.sql
├── dma_schema.sql
├── device_name_schema.sql
├── PostgreSQL.env                # 数据库连接参数
├── TODO.md                       # 分阶段开发流程
└── README.md                     # 本文档
```

各子项目另有独立说明：

- [java-backend/README.md](./java-backend/README.md)
- [vue-frontend/README.md](./vue-frontend/README.md)
- [IOT-Simulate/README.md](./IOT-Simulate/README.md)
- [cpp-engine/README.md](./cpp-engine/README.md)
- [ai-python/README.md](./ai-python/README.md)

---

## 环境要求

### 必需

| 工具 | 版本 | 用途 |
|------|------|------|
| JDK | 25 | Java 后端编译与运行 |
| Maven | 3.9+ | 后端构建 |
| Node.js | 20+ | 前端开发与构建 |
| npm | 随 Node | 前端依赖 |
| Python | 3.12+ | IoT 模拟器、AI 模块 |
| uv | 最新 | Python 依赖管理（推荐） |
| PostgreSQL | 18+ | 业务数据库 |
| PostGIS | 已安装 | 空间数据 |
| TimescaleDB | 已安装 | 时序超表 |

### C++ 引擎（可选，完整演示建议编译）

| 工具 | 说明 |
|------|------|
| MinGW GCC | ≥ 16，支持 C++23 |
| CMake | ≥ 3.25 |
| Ninja | 构建生成器 |
| vcpkg | `zeromq`、`libpqxx`（`x64-mingw-dynamic`） |
| EPANET 2.2 DLL | 可选，放入 `cpp-engine/epanet/lib/` |

### 操作系统

开发与一键脚本针对 **Windows 10/11 + PowerShell** 优化。Linux/macOS 可手动按联调顺序启动各服务，命令见下文「分步手动启动」。

---

## 数据库初始化

### 1. 创建数据库

创建 **UTF-8** 编码数据库（示例库名 `postgres`）：

```sql
CREATE DATABASE postgres ENCODING 'UTF8' TEMPLATE template0;
```

确保已安装 **PostGIS** 与 **TimescaleDB** 扩展。

### 2. 执行一键重建脚本（推荐）

```bash
psql -U postgres -d postgres -f rebuild_database.sql
```

脚本行为：

1. 检测 `public` 模式下是否已有业务表，若有则先移除 TimescaleDB 保留策略并 **DROP 全部业务表**
2. 启用 `postgis`、`timescaledb` 扩展
3. 创建 **17 张业务表**（含外键、索引、CHECK 约束）
4. 将 `device_flow_press`、`device_noise_data` 转为 TimescaleDB 超表
5. 配置保留策略：流量压力 **90 天**、噪声 **30 天**

> 全新环境只用 `rebuild_database.sql` 即可。旧库增量升级可按顺序单独执行 `create_base.sql` → `auth_schema.sql` → `dma_schema.sql` → `device_name_schema.sql`。

### 3. 对齐连接参数

数据库账号密码需与以下文件一致：

- 根目录 `PostgreSQL.env`
- `java-backend/src/main/resources/application-dev.yml`
- `cpp-engine/config/engine.env`（`PG_CONN`）

### 4. 启动后端自动种子化

重建后启动 Java 后端，以下初始化器自动执行（仅空库时写入）：

| 初始化器 | 写入内容 |
|----------|----------|
| `AuthDataInitializer` | RBAC 角色权限、默认管理员 `admin` |
| `IotDemoDataInitializer` | 3 个 DMA 分区 + 18 台命名设备 + 管网拓扑 |

---

## 配置说明

### 数据库 — `PostgreSQL.env`

```
usr = postgres
pwd = <your-password>
database = postgres
```

### Java 后端 — `application-dev.yml`

| 配置节点 | 说明 |
|----------|------|
| `spring.datasource.*` | PostgreSQL JDBC 连接 |
| `waternet.jwt.*` | JWT 密钥、过期时间、登录锁定策略 |
| `waternet.zmq.*` | ZeroMQ 订阅地址（5555/5556）、主题、去重窗口 |
| `waternet.iot.mqtt.*` | MQTT Broker、订阅主题 |
| `waternet.iot.modbus.*` | Modbus 主机、端口、设备 unit-id 映射 |
| `waternet.iot.demo-seed.*` | 演示设备种子开关 |
| `waternet.iot.threshold.*` | 压力/流量异常阈值 |
| `waternet.emergency.*` | 爆管推演最大管段数 |
| `waternet.pressure.*` | 压力调度 YAML 路径 |

### C++ 引擎 — `cpp-engine/config/engine.env`

| 键 | 说明 |
|----|------|
| `PG_CONN` | PostgreSQL 连接串 |
| `ZMQ_BIND` | PUB 绑定地址（默认 `tcp://127.0.0.1:5555`） |
| `AGG_INTERVAL_SEC` | 聚合周期（默认 300 秒） |
| `EPANET_INP` | EPANET 输入文件路径 |

构建后配置文件拷贝至 `cpp-engine/build/config/engine.env`。

### Python AI — `ai-python/config/ai.env` + `apikey.env`

| 文件 | 说明 |
|------|------|
| `config/ai.env` | ZMQ 地址、研判阈值、Deepseek 模型参数 |
| `apikey.env` | `DEEPSEEK_API_KEY`（从 `apikey.env.example` 复制，已 gitignore） |

无 API Key 时自动降级为**规则引擎 + IsolationForest**（`RULE_ONLY_FALLBACK=true`），仍可推送 `AI_ALARM`。

### IoT 模拟器 — `IOT-Simulate/sim_config.py`

设备清单、端口、协议常量与 Java `IotDemoSeedCatalog` 严格对齐。修改后需同步 Java 种子与 `application-dev.yml` 中的 Modbus 映射。

### 前端 — `vue-frontend/.env.development`

```
VITE_API_BASE=/api
```

Vite 将 `/api`、`/ws` 代理至 `http://localhost:8081`。

---

## 快速启动

### 方式一：一键启动（Windows 推荐）

**前置**：PostgreSQL 已启动并完成 `rebuild_database.sql`；C++ 引擎已编译（否则跳过 C++ 窗口）。

```powershell
# 项目根目录
.\start-all.bat
# 或
.\start-all.ps1
```

启动顺序（各服务独立终端窗口）：

1. IoT 模拟器（`:1883` / `:5020`）
2. Java 后端（`:8081`，等待约 18 秒）
3. Python AI（`:5556`）
4. C++ 引擎（`:5555`，需已编译 `waternet_engine.exe`）
5. Vue 前端（`:5173`）

停止服务：

```powershell
.\stop-all.bat
# 或
.\stop-all.ps1
```

`stop-all` 按相反顺序关闭进程树，并清理端口 `5173、5555、5556、8081、5020、1883`。PostgreSQL 不会自动停止。

### 方式二：分步手动启动

```bash
# 0. 确认 PostgreSQL :5432 已就绪

# 1. IoT 模拟器
cd IOT-Simulate
uv run python iot_sim.py

# 2. Java 后端
cd java-backend
mvn spring-boot:run

# 3. Python AI（可选，无 Key 可规则兜底）
cd ai-python
copy apikey.env.example apikey.env   # 按需填入 Key
uv sync
uv run python main.py

# 4. C++ 引擎（可选，需先编译）
cd cpp-engine/build
.\waternet_engine.exe

# 5. Vue 前端
cd vue-frontend
npm install
npm run dev
```

### 访问系统

| 项目 | 值 |
|------|-----|
| 前端地址 | http://localhost:5173 |
| 后端 API | http://localhost:8081/api |
| 默认账号 | `admin` |
| 默认密码 | `Admin@12345` |

---

## 服务端口一览

| 服务 | 端口 | 协议 | 说明 |
|------|------|------|------|
| Vue 开发服务器 | 5173 | HTTP | 浏览器访问入口 |
| Spring Boot | 8081 | HTTP | REST `/api/**` |
| WebSocket 看板 | 8081 | WS | `ws://localhost:8081/ws/dashboard` |
| ZeroMQ（C++） | 5555 | TCP | `FLOW_AGG`，C++ PUB bind |
| ZeroMQ（Python） | 5556 | TCP | `AI_ALARM`，Python PUB bind |
| MQTT Broker | 1883 | TCP | IoT 模拟器内置 |
| Modbus TCP | 5020 | TCP | IoT 模拟器从站 |
| PostgreSQL | 5432 | TCP | 业务数据库 |

---

## 演示账号与权限

### 内置角色

| 角色 | 代码 | 权限范围 |
|------|------|----------|
| 超级管理员 | `SUPER_ADMIN` | 全部菜单、按钮、API |
| 普通用户 | `NORMAL_USER` | 业务菜单（首页、GIS、设备、DMA、压力、工单），无系统管理 |

### 权限模型

- **MENU**：控制侧边栏菜单与动态路由
- **BUTTON**：控制页面内按钮显隐（`auth.hasPerm('btn:xxx')`）
- **API**：后端 `@RequirePermission` 接口级鉴权
- **DATA**：数据范围（如 `data:order:own` 仅看本人工单）

首次空库启动时 `AuthDataInitializer` 自动创建权限树与 `admin` 账号。

---

## 演示设备清单

3 个 DMA 分区 × 6 台设备 = **18 台**（与 `sim_config.py`、`IotDemoSeedCatalog` 对齐）：

| 分区 | 分区代码 | 设备示例 | 类型 |
|------|----------|----------|------|
| 东城 | DC01 | `DC01-IN` 东城-进水表 | Modbus 流量计 |
| 东城 | DC01 | `DC01-TA` / `DC01-TB` 末梢表 | Modbus 流量计 |
| 东城 | DC01 | `dc01-pr-a/b` 压力计、`dc01-noise` 噪声仪 | MQTT |
| 西城 | XC02 | 同上模式（unit-id 4~6） | Modbus + MQTT |
| 南城 | NC03 | 同上模式（unit-id 7~9） | Modbus + MQTT |

| 协议 | 数量 | 采集内容 |
|------|------|----------|
| Modbus TCP | 9 | 流量（+ 部分压力寄存器） |
| MQTT 压力计 | 6 | 压力遥测 |
| MQTT 噪声仪 | 3 | 频率、分贝 |

发布间隔：**5 秒**（`PUBLISH_INTERVAL_SEC`）。

---

## 子模块说明

### Java 后端（`java-backend`）

Spring Boot 单体应用，是所有模块的调用基座。

| 包 | 职责 |
|----|------|
| `auth` | 登录/刷新/登出、用户 CRUD、角色权限分配、登录日志 |
| `device` | 管网设备台账、MQTT 标识校验、批量操作 |
| `dma` | 夜间最小流量统计、产销差计算、统计参数配置 |
| `pressure` | 全局/分区压力调度参数读写（YAML 文件） |
| `iot` | MQTT 订阅解析、Modbus 轮询、异构数据标准化入库 |
| `zeromq` | 订阅 C++/Python 消息、实时看板 WebSocket、AI 预警转工单 |
| `emergency` | 爆管关阀推演、停水范围、态势状态管理、C++ 异常自动检测 |
| `gis` | GIS 概览数据、漏损点位 |
| `order` | 抢修工单分页、指派、状态流转 |

### Vue 前端（`vue-frontend`）

| 能力 | 实现 |
|------|------|
| 登录鉴权 | Pinia 存储 Token，Axios 拦截器自动刷新 |
| 动态路由 | 登录后根据 `GET /api/auth/me` 的 `menus` 注入 |
| GIS 地图 | OpenLayers 矢量图层、热力图、应急态势叠加 |
| 实时看板 | ECharts 双轴时序图 + `useDashboardWs` WebSocket/轮询降级 |
| 类型安全 | `src/types/` 与 Java DTO 字段对齐 |

### IoT 模拟器（`IOT-Simulate`）

纯 Python 实现，**无需** EMQ X、MQTTX、虚拟串口、Modbus Slave 等外部软件：

- 内置 MQTT Broker（`paho-mqtt`）
- Modbus TCP 从站（`pymodbus`）
- 按设备类型生成符合 PostgreSQL CHECK 约束的模拟值

### C++ 实时计算引擎（`cpp-engine`）

| 模块 | 功能 |
|------|------|
| `noise_denoiser` | 中值滤波 + Butterworth IIR + 特征提取 |
| `hydraulic_solver` | Hardy-Cross 迭代（Darcy-Weisbach） |
| `epanet_runner` | EPANET 2.2 水力仿真（无 DLL 时 Fallback） |
| `pg_reader` | 从 PostgreSQL 读取噪声、设备、拓扑 |
| `zmq_publisher` | 推送 `FLOW_AGG` JSON 至 Java |

### Python AI 研判（`ai-python`）

| 模块 | 功能 |
|------|------|
| `deepseek_client` | Deepseek Chat Completions（`deepseek-v4-flash`）结构化 JSON 研判 |
| `leak_analyzer` | 规则引擎 + IsolationForest 异常预筛 |
| `zmq_subscriber` | 订阅 C++ `FLOW_AGG` |
| `zmq_publisher` | 推送 `AI_ALARM` 至 Java |
| `pipeline` | 研判流水线编排、冷却去重 |

---

## REST API 总览

所有接口统一包装为 `ApiResponse<T>`，需 JWT 的接口在 Header 携带 `Authorization: Bearer <accessToken>`。

### 认证 — `/api/auth`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/login` | 登录 |
| POST | `/refresh` | 刷新 Token |
| POST | `/logout` | 登出（当前会话） |
| POST | `/logout-all` | 登出全部会话 |
| GET | `/me` | 当前用户信息与菜单 |
| POST | `/change-password` | 修改密码 |

### 用户与权限 — `/api/users`、`/api/roles`、`/api/permissions`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET/POST/PUT/DELETE | `/api/users/**` | 用户 CRUD、重置密码、分配角色 |
| GET/PUT | `/api/roles/**` | 角色列表、权限分配 |
| GET | `/api/permissions` | 权限树 |
| GET | `/api/login-logs` | 登录日志 |
| GET | `/api/role-change-logs` | 角色变更日志 |

### 设备台账 — `/api/device`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/list`、`/page`、`/statistics` | 列表、分页、统计 |
| GET | `/check-mqtt` | MQTT 标识唯一性校验 |
| GET/POST/PUT/DELETE | `/{deviceId}`、`/batch` | CRUD、批量删除 |
| PUT | `/status/{deviceId}` | 修改设备状态 |

### DMA 漏损 — `/api/dma`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/list` | DMA 分区列表 |
| GET | `/flow/single/day`、`/flow/single/trend`、`/flow/all/day` | 夜间流量统计与趋势 |
| GET | `/balance/single`、`/balance/all`、`/balance/trend` | 产销差计算与趋势 |
| GET/PUT | `/config` | 统计参数配置 |

### 压力调度 — `/api/pressure`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET/PUT | `/global` | 全局参数 |
| GET/PUT | `/zone/{zoneId}`、`/zone/list` | 分区参数 |
| PUT | `/status/{zoneId}` | 启用/禁用 |
| PUT | `/reset/global`、`/reset/{zoneId}` | 重置 |

### IoT 时序 — `/api/iot`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/status` | 接入状态（MQTT/Modbus） |
| GET | `/chart-devices` | 可绘曲线设备列表 |
| GET | `/timeseries?deviceId=&minutes=` | 时序曲线数据 |
| POST | `/reload-devices` | 刷新设备缓存 |

### ZeroMQ 看板 — `/api/zmq`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/status` | 订阅连接状态 |
| GET | `/dashboard` | 看板快照 |
| GET | `/metrics` | 消息处理指标 |

### 抢修工单 — `/api/order`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/page`、`/statistics` | 分页、统计 |
| GET | `/device/{deviceId}`、`/{orderId}` | 按设备/ID 查询 |
| PUT | `/{orderId}/assign`、`/{orderId}/status` | 指派、状态更新 |

### GIS — `/api/gis`

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/overview` | 管网 GIS 概览 |
| GET | `/leak-points` | 漏损点位 |

### 应急调度 — `/api/emergency`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/simulate` | 爆管关阀与停水范围推演 |
| GET | `/active` | 当前应急态势 |
| POST | `/clear` | 清除态势图层 |

### WebSocket

```
ws://localhost:8081/ws/dashboard
```

推送内容：IoT 实时读数、C++ 流量聚合异常、Python AI 预警、工单创建通知。

---

## ZeroMQ 跨语言协议

采用 **多帧消息**：`[topic, jsonBody]`，UTF-8 JSON，协议版本 `1.0`。

### 端口与角色

| 端口 | 发布方 | 订阅方 | 主题 |
|------|--------|--------|------|
| 5555 | C++ 引擎（PUB bind） | Java、Python（SUB connect） | `FLOW_AGG` |
| 5556 | Python AI（PUB bind） | Java（SUB connect） | `AI_ALARM` |

> Python 使用独立发布端口 5556，避免与 C++ PUB 绑定冲突。

### FLOW_AGG（C++ → Java）

关键字段（完整定义见 `FlowAggMessage.java`）：

```json
{
  "version": "1.0",
  "msgId": "uuid",
  "source": "CPP",
  "deviceId": "DC01-IN",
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

`abnormalType` 枚举：`NONE` / `PRESS_LOW` / `PRESS_HIGH` / `FLOW_SPIKE` / `FLOW_PRESS`。  
`isAbnormal=true` 时触发看板预警，并可由 `BurstAutoDetectService` 自动触发爆管推演。

### AI_ALARM（Python → Java）

关键字段（完整定义见 `AiAlarmMessage.java`）：

```json
{
  "version": "1.0",
  "msgId": "uuid",
  "source": "PYTHON",
  "zoneId": 1,
  "deviceId": "DC01-IN",
  "leakLevel": 2,
  "leakLocation": "东城 DMA 东侧主干道",
  "alarmTime": "2026-06-10 09:30:00",
  "alarmDesc": "夜间流量超标，疑似暗漏",
  "confidence": 0.87,
  "evidenceType": "NIGHT_FLOW",
  "suggestAction": "建议现场复核并缩小测漏范围"
}
```

Java 收到后：`AiAlarmHandler` → `RepairOrderCreateService` 自动生成抢修工单（含去重窗口）。

---

## IoT 数据接入协议

### MQTT

| 项目 | 值 |
|------|-----|
| Broker | `tcp://127.0.0.1:1883` |
| 订阅主题 | `waternet/device/+/telemetry` |
| 消息格式 | JSON，`version`、`deviceId`、`collectTime`、类型相关字段 |

设备类型通过 `mqtt_clientid` 与 `pipe_device` 表关联。

### Modbus TCP

| 项目 | 值 |
|------|-----|
| 从站地址 | `127.0.0.1:5020` |
| 轮询间隔 | 5000 ms |
| 映射 | `application-dev.yml` 中 `device-id` ↔ `unit-id` |

流量寄存器缩放：`MODBUS_FLOW_SCALE=100`；压力：`MODBUS_PRESS_SCALE=1000`。

### 入库表

| 表 | 内容 | 保留 |
|----|------|------|
| `device_flow_press` | 流量、压力 | 90 天 |
| `device_noise_data` | 噪声频率、分贝、原始二进制 | 30 天 |

---

## 应急调度（爆管关阀）

### 功能说明

1. **手工推演**：GIS 页面指定爆管管段（起点/终点节点），执行关阀推演
2. **自动检测**：C++ `FLOW_AGG` 异常时 `BurstAutoDetectService` 自动触发
3. **GIS 联动**：爆管管段高亮、停水区域填充、受影响设备按状态着色（`BURST` / `OUTAGE` / `ISOLATED`）
4. **处置方案**：关阀清单、停水通知、分步行动建议

### 推演结果字段

- `valveCloseCount`：需关闭阀门数
- `unservedDeviceCount` / `servedDeviceCount`：停水/正常供水设备数
- `closedValveLabels`：关阀标签列表
- `outageNotifications`：分区停水通知
- `actionPlan`：应急处置步骤
- `affectedDevices`：设备受影响状态

---

## 前端页面与路由

| 路由 | 页面 | 权限菜单 |
|------|------|----------|
| `/dashboard` | 系统首页 | `menu:dashboard` |
| `/gis/map` | 管网 GIS 一张图 | `menu:gis` |
| `/asset/device` | 设备台账 | `menu:device` |
| `/dma/stat` | 漏损统计分析 | `menu:dma-stat` |
| `/pressure/config` | 压力调度配置 | `menu:pressure-config` |
| `/order/list` | 抢修工单 | `menu:repair-order` |
| `/system/user` | 用户管理 | `menu:user` |
| `/system/role` | 角色权限 | `menu:role` |
| `/system/login-log` | 登录日志 | `menu:login-log` |

路由组件映射见 `vue-frontend/src/router/routes.ts`。

---

## 生产构建与部署

### 前端

```bash
cd vue-frontend
npm run build
# 产物：vue-frontend/dist/
npm run preview   # 本地预览
```

### 后端

```bash
cd java-backend
mvn clean package -DskipTests
java -jar target/java-backend-0.1.0.jar
# 产物：java-backend/target/java-backend-0.1.0.jar
```

### C++ 引擎

```powershell
cd cpp-engine
cmake -B build -G "Ninja" `
  -DCMAKE_BUILD_TYPE=Release `
  -DCMAKE_C_COMPILER=gcc `
  -DCMAKE_CXX_COMPILER=g++ `
  -DCMAKE_TOOLCHAIN_FILE=C:/vcpkg/scripts/buildsystems/vcpkg.cmake `
  -DVCPKG_TARGET_TRIPLET=x64-mingw-dynamic
cmake --build build -j8
```

### 单机演示部署建议

- 将前端 `dist/` 交由 Spring Boot 静态资源托管，或继续前后端分离
- 各语言模块以独立进程运行，通过 ZeroMQ / MQTT / JDBC 与 Java 通信
- 无需 Nginx；若对外暴露，注意修改 JWT Secret 与数据库密码

---

## 常见问题排查

| 现象 | 可能原因 | 处理 |
|------|----------|------|
| Java 启动报 `Unsupported class file major version 69` | Spring Boot 版本过低 | 升级至 Spring Boot 3.5+，使用 JDK 25 |
| 前端 401 / 无法登录 | 数据库未初始化或 admin 未种子化 | 执行 `rebuild_database.sql` 后重启后端 |
| 看板无时序数据 | IoT 模拟器未启动 | 先启动 `iot_sim.py`，确认 `:1883`/`:5020` |
| ZMQ 日志提示无消息 | C++/Python 未运行 | 可选模块，不影响 IoT 看板；完整链路需启动引擎与 AI |
| C++ 窗口提示 exe 不存在 | 未编译引擎 | 按 `cpp-engine/README.md` 构建，或忽略该窗口 |
| 端口占用 | 上次未正常停止 | 运行 `stop-all.ps1`，或手动释放 8081/5173 等端口 |
| Deepseek 调用失败 | API Key 无效或未配置 | 检查 `apikey.env`；无 Key 时自动规则兜底 |
| GIS 坐标不准 | 演示数据 | 当前为算法生成坐标，非真实测绘 |
| Modbus 连接失败 | 模拟器端口冲突 | 确认 5020 未被占用，设备 unit-id 与配置一致 |

### 端口冲突自定义

若 8081 被占用，同步修改：

1. `java-backend/src/main/resources/application.yml` → `server.port`
2. `vue-frontend/vite.config.ts` → `server.proxy` 的 `target`

---

## 开发阶段与文档

### 推荐开发顺序

```
Java 后端 → Vue 前端 → IoT 设备接入 → C++ 实时计算 → Python AI → 应急调度 → 全局调优
```

### 阶段完成文档

各阶段详细模块结构树、接口清单、联调说明见 `Doc/` 目录（若已归档）：

| 阶段 | 文档 |
|------|------|
| 第一阶段 | `Doc/第一阶段：Java后端编码(已完成).md` |
| 第二阶段 | `Doc/第二阶段：Vue前端页面编码(已完成).md` |
| 第三阶段 | `Doc/第三阶段：物联网数据接入编码(已完成).md` |
| 第四阶段 1 | `Doc/第四阶段1：C++实时计算引擎编码(已完成).md` |
| 第四阶段 2 | `Doc/第四阶段2：Python AI模块编码(已完成).md` |
| 第四阶段 3 | `Doc/第四阶段3：应急调度编码(已完成).md` |

任务清单：[TODO.md](./TODO.md)

---

## 安全与生产注意事项

1. **修改默认密码**：演示账号 `admin / Admin@12345` 仅用于开发；生产环境必须更换
2. **JWT Secret**：修改 `waternet.jwt.secret`（至少 32 字符）
3. **数据库凭据**：勿将真实密码提交至版本库；`PostgreSQL.env` 与 `application-dev.yml` 应对齐
4. **Deepseek API Key**：仅写入 `apikey.env`（已 gitignore），勿写入 `ai.env`
5. **关闭演示种子**：生产环境设置 `waternet.iot.demo-seed.enabled=false`
6. **禁用默认管理员自动创建**：评估 `AuthDataInitializer` 在生产环境的行为
7. **HTTPS**：对外暴露时应在网关层启用 TLS（本项目演示场景未内置 Nginx）

---

## 许可证

本项目为课程/毕业设计演示用途。EPANET Toolkit 遵循其官方许可；第三方依赖见各子项目 `pom.xml`、`package.json`、`pyproject.toml`、`CMakeLists.txt`。
