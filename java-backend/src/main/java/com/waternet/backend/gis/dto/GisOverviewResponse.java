package com.waternet.backend.gis.dto;

import com.waternet.backend.dma.dto.response.BalanceSingleResult;
import com.waternet.backend.zeromq.dto.response.DashboardSnapshotResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** 管网一张图聚合数据。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GisOverviewResponse {

    @Builder.Default
    private List<GisPipeSegmentDto> pipeSegments = new ArrayList<>();

    @Builder.Default
    private List<DashboardSnapshotResponse.DeviceReading> deviceReadings = new ArrayList<>();

    @Builder.Default
    private List<LeakPointDto> leakPoints = new ArrayList<>();

    @Builder.Default
    private List<BalanceSingleResult> balanceRecords = new ArrayList<>();
}
