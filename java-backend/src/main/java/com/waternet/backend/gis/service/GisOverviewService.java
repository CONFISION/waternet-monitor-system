package com.waternet.backend.gis.service;

import com.waternet.backend.dma.dto.response.BalanceAllResult;
import com.waternet.backend.dma.enums.StatPeriod;
import com.waternet.backend.dma.service.BalanceStatService;
import com.waternet.backend.emergency.model.NetworkGraph;
import com.waternet.backend.emergency.model.TopologyPipe;
import com.waternet.backend.emergency.service.NetworkTopologyLoader;
import com.waternet.backend.gis.dto.GisOverviewResponse;
import com.waternet.backend.gis.dto.GisPipeSegmentDto;
import com.waternet.backend.gis.dto.LeakPointDto;
import com.waternet.backend.gis.util.GeoCoordinateResolver;
import com.waternet.backend.zeromq.dto.response.DashboardSnapshotResponse;
import com.waternet.backend.zeromq.service.RealtimeDashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管网一张图数据聚合：拓扑管段 + 实时遥测 + 漏点定位 + DMA 漏损热力。
 */
@Service
@RequiredArgsConstructor
public class GisOverviewService {

    private final NetworkTopologyLoader topologyLoader;
    private final RealtimeDashboardService dashboardService;
    private final LeakLocalizationService leakLocalizationService;
    private final BalanceStatService balanceStatService;

    public GisOverviewResponse overview() {
        NetworkGraph graph = topologyLoader.load(null);
        DashboardSnapshotResponse snapshot = dashboardService.snapshot();
        List<DashboardSnapshotResponse.DeviceReading> readings = snapshot.getDeviceReadings();
        Map<String, DashboardSnapshotResponse.DeviceReading> readingIndex = readings.stream()
                .collect(Collectors.toMap(DashboardSnapshotResponse.DeviceReading::getDeviceId, r -> r, (a, b) -> b));

        List<GisPipeSegmentDto> segments = new ArrayList<>();
        for (TopologyPipe pipe : graph.getPipes().values()) {
            if (pipe.getFromNode().toUpperCase().startsWith("SRC-")) {
                continue;
            }
            int zoneId = pipe.getZoneId();
            double[] from = GeoCoordinateResolver.resolveNodeCoordinate(zoneId, pipe.getFromNode());
            double[] to = GeoCoordinateResolver.resolveNodeCoordinate(zoneId, pipe.getToNode());
            DashboardSnapshotResponse.DeviceReading fromReading = readingIndex.get(pipe.getFromNode());
            DashboardSnapshotResponse.DeviceReading toReading = readingIndex.get(pipe.getToNode());

            segments.add(GisPipeSegmentDto.builder()
                    .pipeId(pipe.getPipeId())
                    .zoneId(zoneId)
                    .fromNode(pipe.getFromNode())
                    .toNode(pipe.getToNode())
                    .diameterMm(pipe.getDiameterMm())
                    .fromLng(from[0])
                    .fromLat(from[1])
                    .toLng(to[0])
                    .toLat(to[1])
                    .avgFlow(averageFlow(fromReading, toReading))
                    .avgPress(averagePress(fromReading, toReading))
                    .build());
        }

        BalanceAllResult balance = balanceStatService.statAll(StatPeriod.DAY, LocalDate.now());
        List<LeakPointDto> leakPoints = leakLocalizationService.locate(readings);

        return GisOverviewResponse.builder()
                .pipeSegments(segments)
                .deviceReadings(readings)
                .leakPoints(leakPoints)
                .balanceRecords(balance.getRecords())
                .build();
    }

    private BigDecimal averageFlow(DashboardSnapshotResponse.DeviceReading a,
                                   DashboardSnapshotResponse.DeviceReading b) {
        return average(a != null ? a.getAvgFlow() : null, b != null ? b.getAvgFlow() : null);
    }

    private BigDecimal averagePress(DashboardSnapshotResponse.DeviceReading a,
                                    DashboardSnapshotResponse.DeviceReading b) {
        return average(a != null ? a.getAvgPress() : null, b != null ? b.getAvgPress() : null);
    }

    private BigDecimal average(BigDecimal v1, BigDecimal v2) {
        if (v1 == null && v2 == null) {
            return null;
        }
        if (v1 == null) {
            return v2;
        }
        if (v2 == null) {
            return v1;
        }
        return v1.add(v2).divide(BigDecimal.valueOf(2), 4, RoundingMode.HALF_UP);
    }
}
