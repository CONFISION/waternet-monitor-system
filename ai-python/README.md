# WaterNet Python AI 研判模块

第四阶段 2：Deepseek API 鉴权调用、漏损 AI 研判、ZeroMQ 数据订阅、结果推送 Java 后端。

## 功能

| 模块 | 说明 |
|------|------|
| `deepseek_client` | Deepseek Chat Completions API（`deepseek-v4-flash`，OpenAI 兼容）鉴权与 JSON 结构化研判 |
| `leak_analyzer` | 规则引擎 + IsolationForest 异常检测预筛选 |
| `zmq_subscriber` | 订阅 C++ `FLOW_AGG`（`tcp://127.0.0.1:5555`） |
| `zmq_publisher` | 推送 `AI_ALARM` 至 Java（`tcp://127.0.0.1:5556`） |
| `pipeline` | 研判流水线编排 |

## 快速启动

```bash
cd ai-python

# 安装依赖
uv sync

# 配置 API Key
copy apikey.env.example apikey.env
# 编辑 apikey.env 填入 Deepseek API Key

# 启动（需 Java 后端 + C++ 引擎已运行）
uv run python main.py
```

## 配置

| 文件 | 说明 |
|------|------|
| `config/ai.env` | ZMQ 地址、研判阈值、Deepseek 参数 |
| `apikey.env` | Deepseek API Key（不入库，已 gitignore） |

## ZeroMQ 端口说明

| 端口 | 角色 | 主题 |
|------|------|------|
| 5555 | C++ PUB → Java/Python SUB | `FLOW_AGG` |
| 5556 | Python PUB → Java SUB | `AI_ALARM` |

Python 使用独立发布端口（5556），避免与 C++ 引擎 PUB 绑定冲突。Java 后端订阅两路地址。

## 联调顺序

1. PostgreSQL
2. `IOT-Simulate/iot_sim.py`
3. Java 后端（`mvn spring-boot:run`）
4. C++ 引擎（`waternet_engine`）
5. 本模块（`uv run python main.py`）

## 无 API Key 演示

未配置 Deepseek API Key 时，模块自动降级为**规则引擎 + ML 异常检测**模式（`RULE_ONLY_FALLBACK=true`），仍可推送 `AI_ALARM` 触发工单。

详细说明见 [Doc/第四阶段2：Python AI模块编码(已完成).md](../Doc/第四阶段2：Python%20AI模块编码(已完成).md)。
