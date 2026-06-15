package com.waternet.backend.emergency.controller;

import com.waternet.backend.auth.annotation.RequirePermission;
import com.waternet.backend.common.ApiResponse;
import com.waternet.backend.emergency.dto.BurstSimulateRequest;
import com.waternet.backend.emergency.dto.BurstSimulateResponse;
import com.waternet.backend.emergency.service.BurstSimulateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应急调度接口：爆管关阀、停水范围推演。
 */
@RestController
@RequestMapping("/api/emergency")
@RequiredArgsConstructor
public class EmergencyController {

    private final BurstSimulateService burstSimulateService;

    /**
     * 爆管关阀与停水范围推演（GIS 地图联动展示）。
     */
    @PostMapping("/simulate")
    @RequirePermission("api:emergency:simulate")
    public ApiResponse<BurstSimulateResponse> simulate(@Valid @RequestBody BurstSimulateRequest request) {
        return ApiResponse.ok(burstSimulateService.simulate(request));
    }
}
