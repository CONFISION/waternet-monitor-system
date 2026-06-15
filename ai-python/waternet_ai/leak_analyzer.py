"""
漏损研判引擎：规则预判 + scikit-learn 异常检测。

研判流水线：
  1. 接收 FLOW_AGG 消息，按设备维护滑动窗口缓冲区
  2. 规则层：解析 C++ abnormalType，计算夜间流量/压力偏差得分
  3. 统计层：IsolationForest 多变量异常检测（样本充足时）
  4. 融合层：合并规则与 ML 得分，输出 LeakJudgment 供 Deepseek 参考或独立发布
"""

from __future__ import annotations

import logging
from collections import defaultdict, deque
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Deque

import numpy as np
from sklearn.ensemble import IsolationForest

from waternet_ai.config import AppConfig
from waternet_ai.models import FlowAggMessage, LeakJudgment
from waternet_ai.protocol import (
    ABNORMAL_FLOW_PRESS,
    ABNORMAL_FLOW_SPIKE,
    ABNORMAL_NONE,
    ABNORMAL_PRESS_HIGH,
    ABNORMAL_PRESS_LOW,
    EVIDENCE_COMBINED,
    EVIDENCE_NIGHT_FLOW,
    EVIDENCE_NOISE,
    LEAK_LEVEL_MAX,
    LEAK_LEVEL_MIN,
)

logger = logging.getLogger(__name__)

# DMA 分区 ID → 展示名称（与 Java IotDemoSeedCatalog 对齐）
_ZONE_LABELS: dict[int, str] = {
    1: "东城区DMA（DMA-DC-01）",
    2: "西城区DMA（DMA-XC-02）",
    3: "南城区DMA（DMA-NC-03）",
}


@dataclass(slots=True)
class AnalysisCandidate:
    """通过预筛选、待进入 Deepseek / 发布的候选。"""

    message: FlowAggMessage
    rule_judgment: LeakJudgment
    ml_score: float  # 0~1，越高越异常


class LeakAnalyzer:
    """漏损研判分析器。"""

    def __init__(self, config: AppConfig) -> None:
        self._config = config
        self._buffers: dict[str, Deque[FlowAggMessage]] = defaultdict(
            lambda: deque(maxlen=config.analysis_buffer_size)
        )
        self._last_alarm: dict[str, datetime] = {}
        self._isolation_forest = IsolationForest(
            n_estimators=100,
            contamination=config.anomaly_contamination,
            random_state=42,
        )

    def ingest(self, message: FlowAggMessage) -> AnalysisCandidate | None:
        """
        摄入一条 FLOW_AGG 消息，返回待研判候选；无需研判时返回 None。

        预筛选条件（满足任一）：
          - C++ 标记 isAbnormal=true
          - 规则引擎得分 >= 0.5
          - IsolationForest 异常得分 >= 0.6（缓冲区 >= 5 条时）
        """
        if message.source != "CPP":
            logger.debug("忽略非 CPP 来源消息: source=%s", message.source)
            return None

        buf = self._buffers[message.device_id]
        buf.append(message)

        if self._in_cooldown(message.device_id):
            logger.debug("设备 %s 处于预警冷却期，跳过", message.device_id)
            return None

        rule = self._rule_judge(message)
        ml_score = self._ml_anomaly_score(buf)

        should_analyze = (
            message.is_abnormal
            or rule.confidence >= 0.5
            or ml_score >= 0.6
        )
        if not should_analyze:
            return None

        # 融合置信度：规则与 ML 加权
        fused_confidence = min(1.0, rule.confidence * 0.6 + ml_score * 0.4)
        rule.confidence = fused_confidence
        rule.triggered_by = "COMBINED" if ml_score >= 0.6 else "RULE"

        logger.info(
            "漏损候选 device=%s abnormal=%s rule_conf=%.2f ml_score=%.2f",
            message.device_id,
            message.abnormal_type,
            rule.confidence,
            ml_score,
        )
        return AnalysisCandidate(message=message, rule_judgment=rule, ml_score=ml_score)

    def mark_published(self, device_id: str) -> None:
        """记录预警发布时间，启动冷却计时。"""
        self._last_alarm[device_id] = datetime.now()

    def get_history(self, device_id: str) -> list[FlowAggMessage]:
        """获取设备历史缓冲区快照。"""
        return list(self._buffers.get(device_id, []))

    def finalize_judgment(
        self,
        candidate: AnalysisCandidate,
        ai_judgment: LeakJudgment | None,
    ) -> LeakJudgment | None:
        """
        融合规则预判与 Deepseek 结果，决定是否发布。

        策略：
          - 有 Deepseek 结果：以 AI 为主，置信度下限不低于规则得分
          - 无 Deepseek：规则兜底（需 rule_only_fallback=true）
        """
        rule = candidate.rule_judgment

        if ai_judgment is not None:
            # AI 置信度与规则取较高值，等级取较高者
            merged = LeakJudgment(
                device_id=ai_judgment.device_id,
                zone_id=ai_judgment.zone_id,
                leak_level=max(rule.leak_level, ai_judgment.leak_level),
                leak_location=ai_judgment.leak_location,
                alarm_desc=ai_judgment.alarm_desc,
                confidence=max(rule.confidence, ai_judgment.confidence),
                evidence_type=ai_judgment.evidence_type,
                suggest_action=ai_judgment.suggest_action,
                triggered_by="DEEPSEEK",
            )
        elif self._config.rule_only_fallback:
            merged = rule
        else:
            logger.info("Deepseek 不可用且未启用规则兜底，跳过发布 device=%s", rule.device_id)
            return None

        if merged.confidence < self._config.min_confidence_to_publish:
            logger.info(
                "置信度不足，跳过发布 device=%s confidence=%.2f threshold=%.2f",
                merged.device_id,
                merged.confidence,
                self._config.min_confidence_to_publish,
            )
            return None

        return merged

    def _in_cooldown(self, device_id: str) -> bool:
        last = self._last_alarm.get(device_id)
        if last is None:
            return False
        return datetime.now() - last < timedelta(seconds=self._config.alarm_cooldown_sec)

    def _rule_judge(self, msg: FlowAggMessage) -> LeakJudgment:
        """基于 C++ 异常类型与流量/压力阈值的规则研判。"""
        score = 0.0
        leak_level = LEAK_LEVEL_MIN
        evidence = EVIDENCE_COMBINED
        desc_parts: list[str] = []

        abnormal = msg.abnormal_type or ABNORMAL_NONE

        if abnormal == ABNORMAL_PRESS_LOW:
            score += 0.35
            leak_level = max(leak_level, 2)
            evidence = EVIDENCE_COMBINED
            desc_parts.append(f"压力偏低（均值 {msg.avg_press:.3f} MPa）")
        elif abnormal == ABNORMAL_PRESS_HIGH:
            score += 0.25
            leak_level = max(leak_level, 1)
            desc_parts.append(f"压力偏高（均值 {msg.avg_press:.3f} MPa）")
        elif abnormal == ABNORMAL_FLOW_SPIKE:
            score += 0.45
            leak_level = max(leak_level, 2)
            evidence = EVIDENCE_NIGHT_FLOW
            desc_parts.append(f"流量尖峰（最大 {msg.max_flow:.2f} m³/h）")
        elif abnormal == ABNORMAL_FLOW_PRESS:
            score += 0.55
            leak_level = max(leak_level, 3)
            evidence = EVIDENCE_COMBINED
            desc_parts.append("流量与压力同时异常")

        if msg.is_abnormal and abnormal == ABNORMAL_NONE:
            score += 0.3
            desc_parts.append("C++ 引擎标记异常")

        # 夜间流量特征：进水表设备 ID 以 -IN 结尾
        if msg.device_id.endswith("-IN") and msg.avg_flow > 15.0:
            night_factor = min(1.0, (msg.avg_flow - 15.0) / 50.0)
            score += 0.2 * night_factor
            if night_factor > 0.3:
                evidence = EVIDENCE_NIGHT_FLOW
                desc_parts.append(f"进水表夜间流量偏高（{msg.avg_flow:.2f} m³/h）")

        # 压力骤降
        press_drop = msg.avg_press - msg.min_press
        if press_drop > 0.05:
            score += 0.15
            leak_level = max(leak_level, 2)
            desc_parts.append(f"压力波动大（落差 {press_drop:.3f} MPa）")

        score = min(1.0, score)
        if score >= 0.7:
            leak_level = max(leak_level, 3)
        elif score >= 0.45:
            leak_level = max(leak_level, 2)

        zone_label = _ZONE_LABELS.get(msg.zone_id, f"DMA分区{msg.zone_id}")
        alarm_desc = "；".join(desc_parts) if desc_parts else f"{zone_label} 流量压力模式异常"
        leak_location = f"{zone_label} 设备节点 {msg.device_id}"

        return LeakJudgment(
            device_id=msg.device_id,
            zone_id=msg.zone_id,
            leak_level=leak_level,
            leak_location=leak_location,
            alarm_desc=alarm_desc,
            confidence=score,
            evidence_type=evidence,
            suggest_action="建议核查分区夜间最小流量并安排测漏",
            triggered_by="RULE",
        )

    def _ml_anomaly_score(self, buffer: Deque[FlowAggMessage]) -> float:
        """
        使用 IsolationForest 对 [avg_flow, max_flow, avg_press, min_press] 做异常检测。

        Returns:
            0~1 异常得分；样本不足时返回 0
        """
        if len(buffer) < 5:
            return 0.0

        matrix = np.array(
            [
                [m.avg_flow, m.max_flow, m.avg_press, m.min_press]
                for m in buffer
            ],
            dtype=np.float64,
        )

        try:
            self._isolation_forest.fit(matrix)
            # decision_function: 越小越异常，取最新一条
            decision = self._isolation_forest.decision_function(matrix[-1:])
            # 归一化到 0~1（decision_function 典型范围约 -0.5~0.5）
            raw = float(decision[0])
            score = 1.0 / (1.0 + np.exp(raw * 4.0))
            return float(np.clip(score, 0.0, 1.0))
        except Exception as exc:
            logger.warning("IsolationForest 计算失败: %s", exc)
            return 0.0
