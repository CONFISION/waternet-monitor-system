"""
ZeroMQ PUB 客户端：推送 AI_ALARM 预警至 Java 后端。

绑定独立端口（默认 tcp://127.0.0.1:5556），避免与 C++ PUB（5555）端口冲突。
Java 后端通过第二路 SUB 连接此端口，仅订阅 AI_ALARM 主题。
"""

from __future__ import annotations

import json
import logging
import uuid
from datetime import datetime

import zmq

from waternet_ai.config import AppConfig
from waternet_ai.models import AiAlarmPayload, LeakJudgment
from waternet_ai.protocol import TOPIC_AI_ALARM

logger = logging.getLogger(__name__)


class AiAlarmPublisher:
    """AI_ALARM 主题发布器。"""

    def __init__(self, config: AppConfig) -> None:
        self._config = config
        self._context = zmq.Context()
        self._socket = self._context.socket(zmq.PUB)
        self._socket.setsockopt(zmq.SNDHWM, config.zmq_snd_hwm)
        self._socket.setsockopt(zmq.LINGER, 0)
        self._socket.setsockopt(zmq.SNDTIMEO, 500)
        self._socket.bind(config.zmq_pub_bind)
        logger.info("ZMQ PUB 已绑定: %s topic=%s", config.zmq_pub_bind, TOPIC_AI_ALARM)

    def close(self) -> None:
        self._socket.close()
        self._context.term()
        logger.info("ZMQ PUB 已关闭")

    def publish(self, judgment: LeakJudgment, alarm_time: datetime | None = None) -> bool:
        """
        将研判结果封装为 AI_ALARM 消息并推送。

        Args:
            judgment: 最终漏损研判结果
            alarm_time: 预警时刻，默认当前时间

        Returns:
            发送成功返回 True
        """
        payload = AiAlarmPayload(
            msg_id=str(uuid.uuid4()),
            zone_id=judgment.zone_id,
            device_id=judgment.device_id,
            leak_level=judgment.leak_level,
            leak_location=judgment.leak_location,
            alarm_time=alarm_time or datetime.now(),
            alarm_desc=judgment.alarm_desc,
            confidence=judgment.confidence,
            evidence_type=judgment.evidence_type,
            suggest_action=judgment.suggest_action,
        )

        body = json.dumps(payload.to_json_dict(), ensure_ascii=False)
        try:
            self._socket.send_string(TOPIC_AI_ALARM, flags=zmq.SNDMORE)
            self._socket.send_string(body)
            logger.info(
                "推送 AI_ALARM device=%s level=%d confidence=%.2f evidence=%s triggered_by=%s",
                judgment.device_id,
                judgment.leak_level,
                judgment.confidence,
                judgment.evidence_type,
                judgment.triggered_by,
            )
            return True
        except zmq.Again:
            logger.warning("AI_ALARM 发送超时 device=%s", judgment.device_id)
        except zmq.ZMQError as exc:
            logger.error("AI_ALARM 发送失败 device=%s err=%s", judgment.device_id, exc)
        return False
