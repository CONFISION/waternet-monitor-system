package com.waternet.backend.zeromq.service;

import com.waternet.backend.iot.dto.internal.NormalizedIotReading;
import com.waternet.backend.iot.enums.IotAbnormalType;
import com.waternet.backend.zeromq.config.ZeroMqProperties;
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
 * <p>将 IoT 原始读数、C++ 聚合读数与 Python/C++ 预警事件缓存在内存，供前端看板轮询或 WebSocket 订阅。
 * IoT 原始数据入库由 {@code iot} 模块负责；C++ {@code FLOW_AGG} 仍<strong>不写入时序表</strong>。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RealtimeDashboardService {

    private static final int MAX_ALARM_EVENTS = 50;

    private final DashboardWebSocketHandler webSocketHandler;
    private final ZmqJsonCodec jsonCodec;
    private final com.waternet.backend.iot.service.IotDeviceRegistryService deviceRegistry;
    private final ZeroMqProperties zmqProperties;

    /** 设备最新聚合读数缓存，key = deviceId */
    private final ConcurrentHashMap<String, DashboardSnapshotResponse.DeviceReading> readingCache =
            new ConcurrentHashMap<>();

    /** 最近预警事件（FIFO，上限 50 条） */
    private final ConcurrentLinkedDeque<DashboardSnapshotResponse.AlarmEvent> alarmEvents =
            new ConcurrentLinkedDeque<>();

    /** 同设备同类型预警去重（key → 上次推送时间） */
    private final ConcurrentHashMap<String, LocalDateTime> recentAlarmDedup = new ConcurrentHashMap<>();

    /**
     * 更新 IoT 原始读数缓存并推送看板（MQTT / Modbus 入库成功后调用）。
     */
    public void publishIotReading(NormalizedIotReading reading) {
        DashboardSnapshotResponse.DeviceReading snapshot = DashboardSnapshotResponse.DeviceReading.builder()
                .deviceId(reading.getDeviceId())
                .deviceName(deviceRegistry.resolveDeviceName(reading.getDeviceId()))
                .zoneId(reading.getZoneId())
                .deviceType(reading.getDeviceType())
                .avgFlow(reading.getFlowValue())
                .avgPress(reading.getPressValue())
                .noiseFreq(reading.getNoiseFreq())
                .noiseDb(reading.getNoiseDb())
                .dataSource(reading.getDataSource() != null ? reading.getDataSource().getValue() : null)
                .isAbnormal(reading.isAbnormal())
                .abnormalType(reading.getAbnormalType())
                .collectTime(reading.getCollectTime())
                .receivedAt(LocalDateTime.now())
                .build();

        readingCache.put(reading.getDeviceId(), snapshot);

        if (reading.isAbnormal() && !IotAbnormalType.NONE.getCode().equals(reading.getAbnormalType())) {
            String dedupKey = "IOT:" + reading.getDeviceId() + ":" + reading.getAbnormalType();
            if (shouldEmitAlarm(dedupKey)) {
                alarmEvents.addFirst(DashboardSnapshotResponse.AlarmEvent.builder()
                        .eventType("IOT_ABNORMAL")
                        .msgId(reading.getDeviceId() + "-" + reading.getCollectTime())
                        .deviceId(reading.getDeviceId())
                        .zoneId(reading.getZoneId())
                        .title("IoT 传感异常")
                        .description("异常类型: " + reading.getAbnormalType()
                                + "，flow=" + reading.getFlowValue()
                                + "，press=" + reading.getPressValue()
                                + "，noiseDb=" + reading.getNoiseDb())
                        .eventTime(reading.getCollectTime())
                        .receivedAt(LocalDateTime.now())
                        .orderCreated(false)
                        .build());
                trimAlarmEvents();
            }
        }

        broadcastSnapshot();
        log.debug("IoT 读数已推送看板: deviceId={}", reading.getDeviceId());
    }

    /**
     * 更新 C++ 聚合读数缓存并推送看板。
     */
    public void publishFlowAgg(FlowAggMessage message) {
        DashboardSnapshotResponse.DeviceReading reading = DashboardSnapshotResponse.DeviceReading.builder()
                .deviceId(message.getDeviceId())
                .deviceName(deviceRegistry.resolveDeviceName(message.getDeviceId()))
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
            String dedupKey = "CPP:" + message.getDeviceId() + ":" + message.getAbnormalType();
            if (shouldEmitAlarm(dedupKey)) {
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

    /**
     * 同一设备同一异常类型在配置窗口内只推送一次预警，避免轮询刷屏。
     */
    private boolean shouldEmitAlarm(String dedupKey) {
        int windowMinutes = zmqProperties.getAlarm().getDuplicateWindowMinutes();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowStart = now.minusMinutes(windowMinutes);

        LocalDateTime last = recentAlarmDedup.get(dedupKey);
        if (last != null && !last.isBefore(windowStart)) {
            return false;
        }
        recentAlarmDedup.put(dedupKey, now);
        return true;
    }

    private void broadcastSnapshot() {
        String json = jsonCodec.toJson(snapshot());
        if (StringUtils.hasText(json)) {
            webSocketHandler.broadcast(json);
        }
    }
}
