package com.waternet.backend.zeromq.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 实时看板快照（内存缓存，供 HTTP 轮询或 WebSocket 推送）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DashboardSnapshotResponse {

    /** 各设备最新聚合读数 */
    private List<DeviceReading> deviceReadings;

    /** 最近预警事件（含 C++ 异常信号与 Python AI 预警） */
    private List<AlarmEvent> recentAlarms;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DeviceReading {
        private String deviceId;
        private Integer zoneId;
        private Short deviceType;
        private BigDecimal avgFlow;
        private BigDecimal avgPress;
        private Boolean isAbnormal;
        private String abnormalType;
        private LocalDateTime collectTime;
        private LocalDateTime receivedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlarmEvent {
        private String eventType;
        private String msgId;
        private String deviceId;
        private Integer zoneId;
        private Short leakLevel;
        private String title;
        private String description;
        private LocalDateTime eventTime;
        private LocalDateTime receivedAt;
        private boolean orderCreated;
    }
}
