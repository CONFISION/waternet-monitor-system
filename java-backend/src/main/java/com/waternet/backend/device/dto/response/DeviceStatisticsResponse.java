package com.waternet.backend.device.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 设备数量统计，供系统首页数据看板使用。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeviceStatisticsResponse {

    private long total;

    private long online;

    private long offline;
}
