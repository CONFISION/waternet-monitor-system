package com.waternet.backend.order.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 抢修工单详情响应（联查设备与分区信息，便于前端/联调展示）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RepairOrderResponse {

    private UUID orderId;

    private String deviceId;

    /** 关联设备类型 1~4，设备不存在时为 null */
    private Short deviceType;

    private String deviceTypeName;

    /** 设备所属 DMA 分区 ID */
    private Integer zoneId;

    private String zoneName;

    private Short leakLevel;

    private String leakLevelName;

    private String leakLocation;

    private Short orderStatus;

    private String orderStatusName;

    /** 指派处理人 ID，未指派时为 null */
    private Integer assignUserId;

    /** 指派处理人用户名 */
    private String assignUserName;

    private LocalDateTime createTime;

    private LocalDateTime finishTime;
}
