"""
Deepseek API 鉴权与对话调用。

Deepseek 提供 OpenAI 兼容的 Chat Completions 接口，本模块封装：
  - Bearer Token 鉴权
  - JSON 结构化输出请求
  - 超时 / HTTP 错误 / 响应解析
  - API 不可用时优雅降级（返回 None，由规则引擎兜底）
"""

from __future__ import annotations

import json
import logging
from typing import Any

import httpx

from waternet_ai.config import AppConfig
from waternet_ai.models import FlowAggMessage, LeakJudgment
from waternet_ai.protocol import (
    EVIDENCE_COMBINED,
    EVIDENCE_NIGHT_FLOW,
    EVIDENCE_NOISE,
    LEAK_LEVEL_MAX,
    LEAK_LEVEL_MIN,
    VALID_EVIDENCE_TYPES,
)

logger = logging.getLogger(__name__)

# Deepseek 系统提示词：约束输出 JSON 结构，便于程序解析
_SYSTEM_PROMPT = """你是供水管网漏损研判专家。根据 C++ 引擎聚合的流量/压力数据及异常标记，
输出严格的 JSON（不要 Markdown 代码块），字段如下：
{
  "leakLevel": 1到3的整数（1=一般，2=较重，3=严重）,
  "confidence": 0.00到1.00的小数,
  "alarmDesc": "简短中文预警描述",
  "leakLocation": "漏损位置描述（含 DMA 分区）",
  "evidenceType": "NIGHT_FLOW 或 NOISE 或 COMBINED",
  "suggestAction": "建议处置措施"
}
研判依据：夜间最小流量异常、压力骤降、流量尖峰、C++ 异常类型标记。
若数据不足以判定漏损，leakLevel 设为 1、confidence 低于 0.5。"""


class DeepseekClient:
    """Deepseek Chat Completions 客户端（OpenAI 兼容，默认模型 deepseek-v4-flash）。"""

    def __init__(self, config: AppConfig) -> None:
        self._config = config
        self._client: httpx.Client | None = None

    @property
    def available(self) -> bool:
        """API Key 已配置且未显式禁用时返回 True。"""
        return self._config.deepseek_enabled and bool(self._config.deepseek_api_key)

    def _get_client(self) -> httpx.Client:
        if self._client is None:
            self._client = httpx.Client(
                base_url=self._config.deepseek_base_url,
                timeout=self._config.deepseek_timeout_sec,
                headers={
                    "Authorization": f"Bearer {self._config.deepseek_api_key}",
                    "Content-Type": "application/json",
                },
            )
        return self._client

    def close(self) -> None:
        if self._client is not None:
            self._client.close()
            self._client = None

    def analyze_leak(
        self,
        message: FlowAggMessage,
        history: list[FlowAggMessage],
        rule_hint: LeakJudgment | None = None,
    ) -> LeakJudgment | None:
        """
        调用 Deepseek 进行漏损 AI 研判。

        Args:
            message: 当前触发研判的 FLOW_AGG 消息
            history: 该设备近期历史聚合数据（供时序上下文）
            rule_hint: 规则引擎预判结果（作为参考输入）

        Returns:
            研判结果；API 失败或解析失败时返回 None
        """
        if not self.available:
            logger.warning("Deepseek 未启用或缺少 API Key，跳过 AI 调用")
            return None

        user_content = self._build_user_prompt(message, history, rule_hint)

        payload = {
            "model": self._config.deepseek_model,
            "messages": [
                {"role": "system", "content": _SYSTEM_PROMPT},
                {"role": "user", "content": user_content},
            ],
            "response_format": {"type": "json_object"},
            "temperature": 0.2,
            "max_tokens": 512,
        }

        try:
            logger.info(
                "调用 Deepseek API model=%s device=%s",
                self._config.deepseek_model,
                message.device_id,
            )
            client = self._get_client()
            response = client.post("/chat/completions", json=payload)
            response.raise_for_status()
            body = response.json()
            content = body["choices"][0]["message"]["content"]
            parsed = json.loads(content)
            return self._parse_judgment(parsed, message)
        except httpx.HTTPStatusError as exc:
            logger.error(
                "Deepseek API HTTP 错误: status=%s body=%s",
                exc.response.status_code,
                exc.response.text[:200],
            )
        except (httpx.RequestError, KeyError, json.JSONDecodeError, ValueError) as exc:
            logger.error("Deepseek 调用或响应解析失败: %s", exc)

        return None

    @staticmethod
    def _build_user_prompt(
        message: FlowAggMessage,
        history: list[FlowAggMessage],
        rule_hint: LeakJudgment | None,
    ) -> str:
        """构造用户提示词，包含当前读数、历史摘要与规则预判。"""
        hist_lines = [
            f"  - {h.collect_time:%H:%M:%S} flow={h.avg_flow:.2f}/{h.max_flow:.2f} m³/h "
            f"press={h.avg_press:.3f} MPa abnormal={h.abnormal_type}"
            for h in history[-5:]
        ]
        hint_text = ""
        if rule_hint:
            hint_text = (
                f"\n规则引擎预判: level={rule_hint.leak_level} "
                f"confidence={rule_hint.confidence:.2f} "
                f"evidence={rule_hint.evidence_type} "
                f"desc={rule_hint.alarm_desc}"
            )

        return (
            f"设备ID: {message.device_id}\n"
            f"DMA分区ID: {message.zone_id}\n"
            f"聚合窗口: {message.agg_window_sec}s\n"
            f"当前流量: 均值={message.avg_flow:.2f} 最大={message.max_flow:.2f} m³/h\n"
            f"当前压力: 均值={message.avg_press:.4f} 最小={message.min_press:.4f} "
            f"最大={message.max_press:.4f} MPa\n"
            f"C++异常标记: isAbnormal={message.is_abnormal} type={message.abnormal_type}\n"
            f"采集时刻: {message.collect_time:%Y-%m-%d %H:%M:%S}\n"
            f"近期历史({len(history)}条):\n" + ("\n".join(hist_lines) or "  （无）") + hint_text
        )

    @staticmethod
    def _parse_judgment(data: dict[str, Any], message: FlowAggMessage) -> LeakJudgment:
        """校验并规范化 Deepseek 返回的 JSON 字段。"""
        leak_level = int(data.get("leakLevel", 1))
        leak_level = max(LEAK_LEVEL_MIN, min(LEAK_LEVEL_MAX, leak_level))

        confidence = float(data.get("confidence", 0.5))
        confidence = max(0.0, min(1.0, confidence))

        evidence = str(data.get("evidenceType", EVIDENCE_COMBINED)).upper()
        if evidence not in VALID_EVIDENCE_TYPES:
            # 根据异常类型推断证据类型
            if message.abnormal_type in {"FLOW_SPIKE", "FLOW_PRESS"}:
                evidence = EVIDENCE_NIGHT_FLOW
            else:
                evidence = EVIDENCE_COMBINED

        alarm_desc = str(data.get("alarmDesc", "")).strip()
        if not alarm_desc:
            alarm_desc = f"设备 {message.device_id} AI 研判疑似漏损"

        leak_location = str(data.get("leakLocation", "")).strip()
        if not leak_location:
            leak_location = f"DMA分区{message.zone_id} 管网节点"

        suggest_action = str(data.get("suggestAction", "")).strip()
        if not suggest_action:
            suggest_action = "建议安排巡检并开展相关漏损检测"

        return LeakJudgment(
            device_id=message.device_id,
            zone_id=message.zone_id,
            leak_level=leak_level,
            leak_location=leak_location,
            alarm_desc=alarm_desc,
            confidence=confidence,
            evidence_type=evidence,
            suggest_action=suggest_action,
            triggered_by="DEEPSEEK",
        )
