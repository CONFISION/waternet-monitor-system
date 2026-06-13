package com.waternet.backend.zeromq.service;

import com.waternet.backend.zeromq.dto.message.AiAlarmMessage;
import com.waternet.backend.zeromq.dto.message.FlowAggMessage;
import com.waternet.backend.zeromq.dto.response.DashboardSnapshotResponse;
import com.waternet.backend.zeromq.util.ZmqJsonCodec;
import com.waternet.backend.zeromq.websocket.DashboardWebSocketHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * 实时看板数据缓存与 WebSocket 推送服务。
 *
 * <p>将 C++ 聚合读数与 Python/C++ 预警事件缓存在内存，供前端看板轮询或 WebSocket 订阅。
 * <strong>不写入 device_flow_press 时序表</strong>，严格遵守跨语言读写边界。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RealtimeDashboardService {

    private static final int MAX_ALARM_EVENTS = 50;

    private final DashboardWebSocketHandler webSocketHandler;
    private final ZmqJsonCodec jsonCodec;

    /** 设备最新聚合读数缓存，key = deviceId */
    private final ConcurrentHashMap<String, DashboardSnapshotResponse.DeviceReading> readingCache =
            new ConcurrentHashMap<>();

    /** 最近预警事件（FIFO，上限 50 条） */
    private final ConcurrentLinkedDeque<DashboardSnapshotResponse.AlarmEvent> alarmEvents =
            new ConcurrentLinkedDeque<>();

    /**
     * 更新 C++ 聚合读数缓存并推送看板。
     */
    public void publishFlowAgg(FlowAggMessage message) {
        DashboardSnapshotResponse.DeviceReading reading = DashboardSnapshotResponse.DeviceReading.builder()
                .deviceId(message.getDeviceId())
                .zoneId(message.getZoneId())
                .deviceType(message.getDeviceType())
                .avgFlow(message.getAvgFlow())
                .avgPress(message.getAvgPress())
                .isAbnormal(message.getIsAbnormal())
                .abnormalType(message.getAbnormalType())
                .collectTime(message.getCollectTime())
                .receivedAt(LocalDateTime.now())
                .build();

        readingCache.put(message.getDeviceId(), reading);

        if (Boolean.TRUE.equals(message.getIsAbnormal())) {
            alarmEvents.addFirst(DashboardSnapshotResponse.AlarmEvent.builder()
                    .eventType("CPP_ABNORMAL")
                    .msgId(message.getMsgId())
                    .deviceId(message.getDeviceId())
                    .zoneId(message.getZoneId())
                    .title("流量/压力异常信号")
                    .description("异常类型: " + message.getAbnormalType()
                            + "，avgFlow=" + message.getAvgFlow()
                            + "，avgPress=" + message.getAvgPress())
                    .eventTime(message.getCollectTime())
                    .receivedAt(LocalDateTime.now())
                    .orderCreated(false)
                    .build());
            trimAlarmEvents();
        }

        broadcastSnapshot();
        log.info("C++ 聚合数据已缓存: deviceId={}, abnormal={}", message.getDeviceId(), message.getIsAbnormal());
    }

    /**
     * 发布 Python AI 预警至看板，并标记是否已创建工单。
     */
    public void publishAiAlarm(AiAlarmMessage message, boolean orderCreated) {
        alarmEvents.addFirst(DashboardSnapshotResponse.AlarmEvent.builder()
                .eventType("PYTHON_AI_ALARM")
                .msgId(message.getMsgId())
                .deviceId(message.getDeviceId())
                .zoneId(message.getZoneId())
                .leakLevel(message.getLeakLevel())
                .title("AI 漏损预警")
                .description(message.getAlarmDesc())
                .eventTime(message.getAlarmTime())
                .receivedAt(LocalDateTime.now())
                .orderCreated(orderCreated)
                .build());
        trimAlarmEvents();
        broadcastSnapshot();
        log.info("Python AI 预警已推送看板: deviceId={}, orderCreated={}", message.getDeviceId(), orderCreated);
    }

    /** 获取当前看板快照（HTTP 轮询接口使用） */
    public DashboardSnapshotResponse snapshot() {
        List<DashboardSnapshotResponse.DeviceReading> readings = new ArrayList<>(readingCache.values());
        readings.sort(Comparator.comparing(DashboardSnapshotResponse.DeviceReading::getDeviceId));

        return DashboardSnapshotResponse.builder()
                .deviceReadings(readings)
                .recentAlarms(new ArrayList<>(alarmEvents))
                .build();
    }

    public int readingCacheSize() {
        return readingCache.size();
    }

    public int alarmEventCount() {
        return alarmEvents.size();
    }

    private void trimAlarmEvents() {
        while (alarmEvents.size() > MAX_ALARM_EVENTS) {
            alarmEvents.removeLast();
        }
    }

    private void broadcastSnapshot() {
        String json = jsonCodec.toJson(snapshot());
        if (StringUtils.hasText(json)) {
            webSocketHandler.broadcast(json);
        }
    }
}
