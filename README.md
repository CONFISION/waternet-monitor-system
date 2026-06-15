# 智慧水务供水管网系统

面向单机部署、内网演示场景的供水管网漏损监测与智能调度系统。采用 **Java 后端 + Vue 前端 + PostgreSQL** 为主体，并通过 **ZeroMQ** 对接 C++ 实时计算与 Python AI 研判模块。

> 架构原则：不依赖 Nginx 反向代理。Spring Boot 内置 Web 容器对外提供 API，前端开发环境通过 Vite 代理联调；物联网接入与跨语言通信独立运行，部署更轻量。

---

## 开发进度

| 阶段 | 内容 | 状态 |
|------|------|------|
| 前置 | 需求定稿、数据库建表、实体类生成 | ✅ 已完成 |
| 第一阶段 | Java 后端（鉴权、设备 CRUD、DMA 统计、压力配置、ZeroMQ 客户端） | ✅ 已完成 |
| 第二阶段 | Vue 前端（登录/RBAC、GIS、看板、工单、台账） | ✅ 已完成 |
| 第三阶段 | IoT 数据接入（MQTT、Modbus TCP、WebSocket 推送、异构入库） | ✅ 已完成 |
| 第四阶段 | C++ 实时计算 · Python AI · 应急调度 GIS | ✅ 已完成 |
| 第五阶段 | 全局调优、双环境配置、数据库优化 | ⏳ 待开发 |

详细任务清单见 [TODO.md](./TODO.md)。

---

## 技术栈

| 模块 | 技术 |
|------|------|
| 后端 | Java 25、Spring Boot 3.5、MyBatis-Plus、Spring Security、JWT、JeroMQ |
| 前端 | Vue 3、TypeScript、Vite、Pinia、Element Plus、OpenLayers、ECharts |
| 数据库 | PostgreSQL + PostGIS + TimescaleDB |
| AI（规划） | Python 3.12、pyzmq、scikit-learn |
| 实时计算（规划） | C++20、ZeroMQ、EPANET |

---

## 项目结构

```
SourcesCode/
├── java-backend/          # Spring Boot 后端（核心服务）
├── vue-frontend/          # Vue 3 前端
├── IOT-Simulate/          # Python IoT 设备模拟器（MQTT + Modbus TCP）
├── ai-python/             # Python AI 研判模块（Deepseek + ZeroMQ，第四阶段2）
├── Doc/                   # 各阶段完成文档
├── rebuild_database.sql   # 一键重建（检测清理 + 全量建表，推荐）
├── create_base.sql        # 历史增量脚本（基础表）
├── auth_schema.sql        # 历史增量脚本（鉴权扩展）
├── dma_schema.sql         # 历史增量脚本（DMA 统计）
├── device_name_schema.sql # 历史增量脚本（设备名称字段）
├── PostgreSQL.env         # 数据库连接参数（与后端 dev 配置对齐）
├── TODO.md                # 分阶段开发流程
└── README.md
```

---

## 环境要求

- **JDK 25**（LTS）
- **Maven 3.9+**
- **Node.js 20+**、npm
- **Python3.12+**、uv
- **PostgreSQL 18+**，并安装 **PostGIS**、**TimescaleDB** 扩展

> Spring Boot 需 **3.5+** 才支持 JDK 25。若使用 3.2.x 会出现 `Unsupported class file major version 69` 启动失败。

---

## 数据库初始化

1. 创建 UTF-8 编码数据库（示例库名 `postgres`）。
2. 执行根目录一键重建脚本（**会先检测并清理已有业务表，再按最新结构重建**）：

```bash
psql -U postgres -d postgres -f rebuild_database.sql
```

该脚本已合并 `create_base.sql`、`auth_schema.sql`、`dma_schema.sql`、`device_name_schema.sql` 的全部表结构（含 `pipe_device.device_use`、`device_name` 等字段）。

> 若仅需增量升级旧库，仍可按顺序单独执行上述 4 个历史脚本；全新环境推荐只用 `rebuild_database.sql`。

3. 数据库账号密码与 `PostgreSQL.env`、`java-backend/src/main/resources/application-dev.yml` 保持一致。
4. 重建后启动 Java 后端，`AuthDataInitializer` 与 `IotDemoDataInitializer` 会自动写入 RBAC 与 18 台演示设备。

---

## 快速启动

### 1. 启动 Java 后端

```bash
cd java-backend
mvn spring-boot:run
```

- 默认端口：**8081**（避开本机 Apache httpd 占用的 8080）
- 激活配置：`dev`
- 首次启动会自动初始化 RBAC 角色权限与默认管理员

### 2. 启动 Vue 前端

```bash
cd vue-frontend
npm install
npm run dev
```

- 开发地址：**http://localhost:5173**
- Vite 将 `/api`、`/ws` 代理至 `http://localhost:8081`

### 3. 登录

| 项目 | 值 |
|------|-----|
| 用户名 | `admin` |
| 密码 | `Admin@12345` |

账号由 `AuthDataInitializer` 在数据库为空时自动创建。

---

## 服务端口一览

| 服务 | 端口 | 说明 |
|------|------|------|
| Vue 开发服务器 | 5173 | 浏览器访问入口 |
| Spring Boot API | 8081 | REST `/api/**` |
| WebSocket 看板 | 8081 | `ws://localhost:8081/ws/dashboard` |
| ZeroMQ 订阅 | 5555 | C++/Python 推送（`tcp://127.0.0.1:5555`） |
| MQTT Broker（内置 Python） | 1883 | IoT 模拟器内置 Broker |
| Modbus TCP 模拟 | 5020 | IoT 模拟器 Modbus 从站 |
| PostgreSQL | 5432 | 业务数据库 |

---

## 后端模块说明

| 包路径 | 功能 |
|--------|------|
| `auth` | JWT 登录、RBAC 权限、用户/角色/登录日志 |
| `device` | 管网设备基础信息 CRUD |
| `dma` | DMA 分区夜间最小流量、产销差统计 |
| `pressure` | 管网压力调度参数配置（YAML 持久化） |
| `zeromq` | ZeroMQ 订阅、实时看板、AI 预警转工单 |
| `iot` | MQTT 订阅、Modbus TCP 轮询、异构入库、看板推送 |
| `order` | 抢修工单查询 |

---

## 前端页面

- 登录 / 系统首页看板
- OpenLayers 管网 GIS、漏损热力图
- 实时流量压力图表（WebSocket + HTTP 降级）
- 设备台账、抢修工单、DMA 统计、压力配置
- 用户管理、角色权限、登录日志（管理员）

模块结构与联调说明见 [Doc/第二阶段：Vue前端页面编码(已完成).md](./Doc/第二阶段：Vue前端页面编码(已完成).md)。

---

## 生产构建

```bash
# 前端
cd vue-frontend
npm run build
# 产物：vue-frontend/dist/

# 后端
cd java-backend
mvn clean package
# 产物：java-backend/target/java-backend-0.1.0.jar
```

单机演示可将前端 `dist/` 交由 Spring Boot 静态资源托管，或继续前后端分离部署。

---

## 相关文档

- [TODO.md](./TODO.md) — 分阶段开发流程
- [Doc/README.md](./Doc/README.md) — 各阶段完成说明（每阶段一篇）
- [vue-frontend/README.md](./vue-frontend/README.md) — 前端子项目说明

---

## 注意事项

1. **端口冲突**：若 8081 被占用，修改 `java-backend/src/main/resources/application.yml` 中 `server.port`，并同步更新 `vue-frontend/vite.config.ts` 代理地址。
2. **ZeroMQ**：Java 订阅 `5555`（C++ FLOW_AGG）与 `5556`（Python AI_ALARM）；无发布端时仅日志提示，不影响其他功能。
3. **GIS 坐标**：当前为演示算法生成，非真实测绘数据。
4. **生产环境**：务必修改 JWT Secret、数据库密码，并关闭 `AuthDataInitializer` 默认管理员逻辑。
