package com.waternet.backend.gis.util;

import java.util.Map;

/**
 * GIS 坐标解析（与前端 {@code utils/geo.ts} 算法一致，保证前后端点位对齐）。
 */
public final class GeoCoordinateResolver {

    private static final double DEMO_CENTER_LNG = 116.397428;
    private static final double DEMO_CENTER_LAT = 39.90923;
    private static final double SPREAD = 0.004;

    private static final Map<Integer, double[]> ZONE_OFFSETS = Map.of(
            1, new double[]{0, 0},
            2, new double[]{0.012, 0.008},
            3, new double[]{-0.01, 0.006},
            4, new double[]{0.006, -0.009},
            5, new double[]{-0.008, -0.007}
    );

    private GeoCoordinateResolver() {
    }

    public static double[] resolveDeviceCoordinate(int zoneId, String deviceId) {
        double[] zoneOffset = ZONE_OFFSETS.getOrDefault(zoneId, fallbackOffset(zoneId));
        double h1 = hash01(deviceId);
        double h2 = hash01(new StringBuilder(deviceId).reverse().toString());
        return new double[]{
                DEMO_CENTER_LNG + zoneOffset[0] + (h1 - 0.5) * SPREAD,
                DEMO_CENTER_LAT + zoneOffset[1] + (h2 - 0.5) * SPREAD
        };
    }

    public static double[] resolveZoneCenter(int zoneId) {
        double[] offset = ZONE_OFFSETS.getOrDefault(zoneId, fallbackOffset(zoneId));
        return new double[]{DEMO_CENTER_LNG + offset[0], DEMO_CENTER_LAT + offset[1]};
    }

    public static double[] resolveNodeCoordinate(int zoneId, String nodeId) {
        if (nodeId != null && nodeId.toUpperCase().startsWith("SRC-")) {
            return resolveZoneCenter(zoneId);
        }
        return resolveDeviceCoordinate(zoneId, nodeId);
    }

    private static double[] fallbackOffset(int zoneId) {
        return new double[]{(zoneId % 5) * 0.005, (zoneId % 3) * 0.004};
    }

    private static double hash01(String input) {
        int hash = 0;
        for (int i = 0; i < input.length(); i++) {
            hash = (hash << 5) - hash + input.charAt(i);
        }
        return Math.abs(hash % 10000) / 10000.0;
    }
}
