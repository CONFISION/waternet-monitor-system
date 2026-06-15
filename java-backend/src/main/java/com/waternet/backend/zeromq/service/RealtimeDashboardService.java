package com.waternet.backend.zeromq.service;

import com.waternet.backend.dma.service.DmaQueryService;
import com.waternet.backend.emergency.service.BurstAutoDetectService;
import com.waternet.backend.iot.dto.internal.NormalizedIotReading;
import com.waternet.backend.iot.enums.IotAbnormalType;
import com.waternet.backend.iot.enums.IotDataSource;
import com.waternet.backend.zeromq.config.ZeroMqProperties;
import com.waternet.backend.zeromq.dto.message.AiAlarmMessage;
import com.waternet.backend.zeromq.dto.message.FlowAggMessage;
import com.waternet.backend.zeromq.dto.response.DashboardSnapshotResponse;
import com.waternet.backend.zeromq.enums.FlowAbnormalType;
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
    private final DmaQueryService dmaQueryService;
    private final BurstAutoDetectService burstAutoDetectService;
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
                String deviceName = deviceRegistry.resolveDeviceName(reading.getDeviceId());
                String location = resolveLeakLocation(reading.getZoneId(), null);
                String reason = resolveIotAbnormalLabel(reading.getAbnormalType());
                alarmEvents.addFirst(DashboardSnapshotResponse.AlarmEvent.builder()
                        .eventType("IOT_ABNORMAL")
                        .msgId(reading.getDeviceId() + "-" + reading.getCollectTime())
                        .deviceId(reading.getDeviceId())
                        .deviceName(deviceName)
                        .zoneId(reading.getZoneId())
                        .leakLocation(location)
                        .alarmReason(reason)
                        .title("IoT 传感异常")
                        .description(reason + "（flow=" + reading.getFlowValue()
                                + "，press=" + reading.getPressValue()
                                + "，noiseDb=" + reading.getNoiseDb() + "）")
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
     *
     * <p>若该设备已有 MQTT/Modbus 实测缓存，则<strong>不覆盖</strong>流量/压力数值
     * （避免 EPANET 仿真均值盖掉 IoT 时序）；仅合并异常标记并触发预警。</p>
     */
    public void publishFlowAgg(FlowAggMessage message) {
        DashboardSnapshotResponse.DeviceReading existing = readingCache.get(message.getDeviceId());
        if (existing != null && isIotTelemetry(existing.getDataSource())) {
            if (Boolean.TRUE.equals(message.getIsAbnormal())) {
                existing.setIsAbnormal(true);
                existing.setAbnormalType(message.getAbnormalType());
                emitCppAbnormalAlarm(message);
                burstAutoDetectService.onFlowAbnormal(message);
            }
            broadcastSnapshot();
            log.debug("FLOW_AGG 不覆盖 IoT 实测: deviceId={}", message.getDeviceId());
            return;
        }

        DashboardSnapshotResponse.DeviceReading reading = DashboardSnapshotResponse.DeviceReading.builder()
                .deviceId(message.getDeviceId())
                .deviceName(deviceRegistry.resolveDeviceName(message.getDeviceId()))
                .zoneId(message.getZoneId())
                .deviceType(message.getDeviceType())
                .avgFlow(message.getAvgFlow())
                .avgPress(message.getAvgPress())
                .dataSource((short) 3)
                .isAbnormal(message.getIsAbnormal())
                .abnormalType(message.getAbnormalType())
                .collectTime(message.getCollectTime())
                .receivedAt(LocalDateTime.now())
                .build();

        readingCache.put(message.getDeviceId(), reading);

        if (Boolean.TRUE.equals(message.getIsAbnormal())) {
            emitCppAbnormalAlarm(message);
            burstAutoDetectService.onFlowAbnormal(message);
        }

        broadcastSnapshot();
        log.info("C++ 聚合数据已缓存: deviceId={}, abnormal={}", message.getDeviceId(), message.getIsAbnormal());
    }

    private void emitCppAbnormalAlarm(FlowAggMessage message) {
        String dedupKey = "CPP:" + message.getDeviceId() + ":" + message.getAbnormalType();
        if (!shouldEmitAlarm(dedupKey)) {
            return;
        }
        alarmEvents.addFirst(DashboardSnapshotResponse.AlarmEvent.builder()
                .eventType("CPP_ABNORMAL")
                .msgId(message.getMsgId())
                .deviceId(message.getDeviceId())
                .deviceName(deviceRegistry.resolveDeviceName(message.getDeviceId()))
                .zoneId(message.getZoneId())
                .leakLocation(resolveLeakLocation(message.getZoneId(), null))
                .alarmReason(resolveFlowAbnormalLabel(message.getAbnormalType()))
                .title("流量/压力异常信号")
                .description(resolveFlowAbnormalLabel(message.getAbnormalType())
                        + "（avgFlow=" + message.getAvgFlow()
                        + "，avgPress=" + message.getAvgPress() + "）")
                .eventTime(message.getCollectTime())
                .receivedAt(LocalDateTime.now())
                .orderCreated(false)
                .build());
        trimAlarmEvents();
    }

    private boolean isIotTelemetry(Short dataSource) {
        if (dataSource == null) {
            return false;
        }
        return dataSource == IotDataSource.MQTT.getValue()
                || dataSource == IotDataSource.MODBUS_TCP.getValue();
    }

    /**
     * 发布 Python AI 预警至看板，并标记是否已创建工单。
     */
    public void publishAiAlarm(AiAlarmMessage message, boolean orderCreated) {
        String deviceName = deviceRegistry.resolveDeviceName(message.getDeviceId());
        String location = resolveLeakLocation(message.getZoneId(), message.getLeakLocation());
        String reason = StringUtils.hasText(message.getAlarmDesc())
                ? message.getAlarmDesc()
                : "AI 研判漏损预警";
        alarmEvents.addFirst(DashboardSnapshotResponse.AlarmEvent.builder()
                .eventType("PYTHON_AI_ALARM")
                .msgId(message.getMsgId())
                .deviceId(message.getDeviceId())
                .deviceName(deviceName)
                .zoneId(message.getZoneId())
                .leakLevel(message.getLeakLevel())
                .leakLocation(location)
                .alarmReason(reason)
                .title("AI 漏损预警")
                .description(reason)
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

    private String resolveLeakLocation(Integer zoneId, String leakLocation) {
        if (StringUtils.hasText(leakLocation)) {
            return leakLocation;
        }
        return resolveZoneName(zoneId);
    }

    private String resolveZoneName(Integer zoneId) {
        if (zoneId == null) {
            return "未知分区";
        }
        try {
            return dmaQueryService.loadZone(zoneId).getZoneName();
        } catch (Exception ex) {
            return "DMA-" + zoneId;
        }
    }

    private String resolveFlowAbnormalLabel(String abnormalType) {
        if (!StringUtils.hasText(abnormalType)) {
            return "流量/压力异常";
        }
        for (FlowAbnormalType type : FlowAbnormalType.values()) {
            if (type.getCode().equalsIgnoreCase(abnormalType)) {
                return type.getLabel();
            }
        }
        return abnormalType;
    }

    private String resolveIotAbnormalLabel(String abnormalType) {
        if (!StringUtils.hasText(abnormalType)) {
            return "传感数据异常";
        }
        return switch (abnormalType.toUpperCase()) {
            case "PRESS_LOW" -> "压力低于下限";
            case "PRESS_HIGH" -> "压力高于上限";
            case "FLOW_SPIKE" -> "流量异常波动";
            case "NOISE_HIGH" -> "噪声分贝超标";
            default -> abnormalType;
        };
    }
}
