# **第二阶段：Vue 前端页面编码 — 已完成，项目可正常编译**

---

## 模块结构

前端工程位于与 `java-backend` 平级的 **`vue-frontend/`** 目录，技术栈：**Vue 3 + TypeScript + Vite + Pinia + Vue Router + Element Plus + OpenLayers + ECharts**。

```
vue-frontend/
├── package.json
├── vite.config.ts              # 开发代理 /api、/ws → Spring Boot 8080
├── tsconfig.app.json
├── .env.development
├── index.html
└── src/
    ├── main.ts                 # 应用入口
    ├── App.vue
    ├── api/                    # 与 Java REST 对齐的接口封装
    │   ├── auth.ts
    │   ├── device.ts
    │   ├── dma.ts
    │   ├── order.ts
    │   ├── zmq.ts
    │   ├── pressure.ts
    │   ├── user.ts
    │   ├── role.ts
    │   └── loginLog.ts
    ├── types/                  # TypeScript 类型（字段与 Java DTO 一致）
    ├── utils/
    │   ├── request.ts          # Axios 拦截器、JWT 刷新、统一解包
    │   ├── permission.ts       # 权限/菜单工具
    │   └── geo.ts              # GIS 演示坐标（zoneId/deviceId 确定性映射）
    ├── stores/
    │   └── auth.ts             # 登录态、RBAC 菜单、按钮权限
    ├── router/
    │   ├── index.ts            # 路由守卫 + 动态路由注入
    │   └── routes.ts           # routePath → 页面组件映射
    ├── composables/
    │   └── useDashboardWs.ts   # WebSocket 看板 + HTTP 轮询降级
    ├── layouts/
    │   └── MainLayout.vue      # 侧边栏 + 顶栏 + 内容区
    ├── components/
    │   ├── common/StatCard.vue
    │   ├── gis/OlMapView.vue   # OpenLayers 底图/管线/设备/热力图
    │   └── monitor/FlowPressureChart.vue
    ├── styles/
    │   ├── variables.scss
    │   └── index.scss
    └── views/
        ├── login/LoginView.vue
        ├── dashboard/DashboardView.vue      # 系统首页 + 实时看板
        ├── gis/GisMapView.vue               # GIS + 漏损热力图切换
        ├── asset/DeviceLedgerView.vue       # 设备台账 CRUD
        ├── order/RepairOrderView.vue        # 抢修工单
        ├── dma/DmaStatView.vue              # 产销差统计表
        ├── pressure/PressureConfigView.vue  # 压力调度配置
        ├── system/                          # 管理员页面
        │   ├── UserManageView.vue
        │   ├── RoleManageView.vue
        │   └── LoginLogView.vue
        └── error/
            ├── ForbiddenView.vue
            └── NotFoundView.vue
```

---

## 第二阶段编码清单完成状态

| 序号 | 模块 | 对应页面/组件 | 状态 |
| ---- | ---- | ---- | ---- |
| 1 | 登录、权限侧边栏、系统首页面板 | `LoginView` / `MainLayout` / `DashboardView` | ✅ |
| 2 | OpenLayers 管网 GIS 底图、设备点位标注 | `GisMapView` + `OlMapView` | ✅ |
| 3 | 漏损热力图、实时流量压力看板 | GIS 热力图 Tab + `FlowPressureChart` + `useDashboardWs` | ✅ |
| 4 | 工单管理、管网资产台账 | `RepairOrderView` / `DeviceLedgerView` | ✅ |

**附加完成（与后端菜单对齐）：** DMA 漏损统计表、压力调度配置、用户/角色/登录日志管理页。

---

## 与后端 RBAC 菜单映射

前端**不硬编码菜单**，登录后从 `GET /api/auth/me` 的 `menus` 树动态生成侧边栏，并按 `routePath` 注入路由。

| 权限码 | 菜单名称 | 前端路由 | 页面 |
| ---- | ---- | ---- | ---- |
| `menu:dashboard` | 系统首页 | `/dashboard` | DashboardView |
| `menu:gis` | 管网 GIS | `/gis/map` | GisMapView |
| `menu:device` | 设备台账 | `/asset/device` | DeviceLedgerView |
| `menu:dma-stat` | 漏损统计分析 | `/dma/stat` | DmaStatView |
| `menu:pressure-config` | 压力调度配置 | `/pressure/config` | PressureConfigView |
| `menu:repair-order` | 抢修工单 | `/order/list` | RepairOrderView |
| `menu:user` | 用户管理 | `/system/user` | UserManageView |
| `menu:role` | 角色权限 | `/system/role` | RoleManageView |
| `menu:login-log` | 登录日志 | `/system/login-log` | LoginLogView |

按钮级权限通过 `permissions` 扁平列表 + `auth.hasPerm('btn:xxx')` 控制显隐，与后端 `RequirePermission` 双重校验。

---

## 核心功能说明

### 1. 登录与鉴权

- 登录：`POST /api/auth/login`，保存 Access/Refresh Token 与用户信息。
- 请求头自动附加 `Authorization: Bearer <token>`。
- 401 时自动调用 `POST /api/auth/refresh` 续期；失败跳转登录页。
- 路由守卫：未登录 → `/login`；无菜单权限 → `/403`。

### 2. 系统首页（实时看板）

- KPI 卡片：设备统计、工单待处理数、ZeroMQ 连接状态。
- **实时流量压力看板**：`useDashboardWs` 优先连接 `ws://host/ws/dashboard`；失败降级 5 秒 HTTP 轮询 `GET /api/zmq/dashboard`。
- ECharts 双轴图展示各设备 `avgFlow` / `avgPress`。
- 最近预警时间线（C++ 异常 + Python AI 预警）。

### 3. 管网 GIS

- 底图：OpenStreetMap（`ol/source/OSM`）。
- 演示管线：按 DMA 分区中心向各设备放射状线段（`pipe_topology` 暂无 REST 接口，前端用确定性几何演示）。
- 设备标注：颜色区分 4 类设备，灰色表示离线。
- **漏损热力图**：调用 `GET /api/dma/balance/all?period=DAY`，以分区中心为热力点，权重 = 产销差率。

> **坐标说明**：`pipe_device` 表无经纬度字段，`utils/geo.ts` 按 `zoneId + deviceId` 生成稳定 WGS84 坐标，仅供演示与答辩；第三阶段物联网接入后可替换为真实坐标。

### 4. 设备台账

- 分页筛选：分区 / 类型 / 在线状态 / MQTT 标识。
- CRUD + 批量删除 + 在线状态切换（权限码 `btn:device:*` / `api:device:*`）。
- 新增/编辑前调用 `GET /api/device/check-mqtt` 校验标识唯一性。

### 5. 抢修工单

- 分页 + 状态/漏损等级筛选。
- 顶部 KPI：total / pending / inProgress / completed。
- 详情抽屉联查设备与分区信息。

---

## 本地启动与联调

### 前置条件

1. PostgreSQL 已建库，Java 后端可正常启动（端口 **8080**）。
2. 默认管理员：`admin` / `Admin@12345`（由 `AuthDataInitializer` 种子数据提供）。

### 启动命令

```bash
# 终端 1：Java 后端
cd java-backend
mvn spring-boot:run

# 终端 2：Vue 前端
cd vue-frontend
npm install
npm run dev
```

浏览器访问：**http://localhost:5173**

Vite 已将 `/api/**` 和 `/ws/**` 代理至 `http://localhost:8080`，**无需 Nginx**。

### 生产构建

```bash
cd vue-frontend
npm run build
# 产物输出至 vue-frontend/dist/
```

单机演示可将 `dist/` 静态文件交由 Spring Boot `spring.web.resources.static-locations` 托管，或继续前后端分离部署。

---

## 依赖版本（package.json 摘要）

| 依赖 | 用途 |
| ---- | ---- |
| vue ^3.5 | 框架 |
| vue-router ^4.6 | 路由 + 动态菜单 |
| pinia ^3.0 | 状态管理 |
| element-plus ^2.14 | UI 组件库 |
| axios ^1.17 | HTTP 客户端 |
| ol ^10.9 | OpenLayers GIS |
| echarts ^6.1 | 实时流量压力图表 |
| sass ^1.101 | 样式预处理 |

---

## 注意事项

1. **动态路由**：首次进入受保护页面时，路由守卫根据 `menus` 注入子路由；登出后建议刷新页面以清理路由状态。
2. **GIS 坐标**：当前为演示算法生成，非真实测绘数据；后续可增加 `pipe_topology` GeoJSON 接口替换演示管线。
3. **WebSocket**：看板 WS 与后端一致，Security 已放行 `/ws/**`；生产环境建议增加 Token 握手校验。
4. **权限种子**：若数据库 RBAC 已初始化且缺少新菜单，需清空角色权限表后重启 Java，或手动补录权限数据。
5. **CORS**：开发环境走 Vite 同源代理；若前端直连 8080 静态资源，需依赖后端 `WebMvcConfig` 已配置的 CORS。

---

## 第二阶段完成状态

| 序号 | 模块 | 状态 |
| ---- | ---- | ---- |
| 1 | 登录、权限侧边栏、系统首页面板 | ✅ |
| 2 | OpenLayers GIS 底图与设备标注 | ✅ |
| 3 | 漏损热力图、实时流量压力看板 | ✅ |
| 4 | 工单管理、管网资产台账 | ✅ |

**第二阶段 Vue 前端页面编码全部完成，`npm run build` 编译通过。**
