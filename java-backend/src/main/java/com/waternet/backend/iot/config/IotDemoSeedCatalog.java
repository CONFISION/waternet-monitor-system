package com.waternet.backend.iot.config;

import com.waternet.backend.device.enums.DeviceType;
import com.waternet.backend.dma.enums.DeviceUse;

import java.util.List;

/**
 * IoT 联调演示数据目录：3 个 DMA 分区 × 6 台设备 = 18 台。
 *
 * <p>与 Python {@code sim_config.py}、{@code application-dev.yml} Modbus 映射严格对齐。</p>
 */
public final class IotDemoSeedCatalog {

    private IotDemoSeedCatalog() {
    }

    public record ZoneSpec(String code, String name, String remark) {
    }

    /**
     * @param modbusUnitId Modbus 从站单元号；MQTT 专用设备为 {@code null}
     */
    public record DeviceSpec(
            String deviceId,
            String deviceName,
            DeviceType type,
            String mqttClientId,
            DeviceUse deviceUse,
            Integer modbusUnitId
    ) {
        public boolean isModbus() {
            return modbusUnitId != null;
        }

        public boolean isMqttTelemetry() {
            return type == DeviceType.PRESSURE_METER || type == DeviceType.NOISE_RECORDER;
        }
    }

    public static final List<ZoneSpec> ZONES = List.of(
            new ZoneSpec("DMA-DC-01", "东城区DMA", "演示分区：东城片区夜间最小流量与产销差"),
            new ZoneSpec("DMA-XC-02", "西城区DMA", "演示分区：西城片区夜间最小流量与产销差"),
            new ZoneSpec("DMA-NC-03", "南城区DMA", "演示分区：南城片区夜间最小流量与产销差")
    );

    /** 18 台演示设备（每分区：进水表 + 2 末梢表 + 2 压力计 + 1 噪声仪） */
    public static final List<DeviceSpec> DEVICES = List.of(
            // 东城区
            new DeviceSpec("DC01-IN",   "东城-进水表",  DeviceType.ELECTROMAGNETIC_FLOWMETER, "dc01-in",    DeviceUse.INFLOW,  1),
            new DeviceSpec("DC01-TA",   "东城-末梢表A", DeviceType.ELECTROMAGNETIC_FLOWMETER, "dc01-ta",    DeviceUse.TERMINAL, 2),
            new DeviceSpec("DC01-TB",   "东城-末梢表B", DeviceType.ELECTROMAGNETIC_FLOWMETER, "dc01-tb",    DeviceUse.TERMINAL, 3),
            new DeviceSpec("DC01-PA",   "东城-压力A",   DeviceType.PRESSURE_METER,            "dc01-pr-a",  DeviceUse.GENERAL, null),
            new DeviceSpec("DC01-PB",   "东城-压力B",   DeviceType.PRESSURE_METER,            "dc01-pr-b",  DeviceUse.GENERAL, null),
            new DeviceSpec("DC01-NO",   "东城-噪声仪",  DeviceType.NOISE_RECORDER,            "dc01-noise", DeviceUse.GENERAL, null),
            // 西城区
            new DeviceSpec("XC02-IN",   "西城-进水表",  DeviceType.ELECTROMAGNETIC_FLOWMETER, "xc02-in",    DeviceUse.INFLOW,  4),
            new DeviceSpec("XC02-TA",   "西城-末梢表A", DeviceType.ELECTROMAGNETIC_FLOWMETER, "xc02-ta",    DeviceUse.TERMINAL, 5),
            new DeviceSpec("XC02-TB",   "西城-末梢表B", DeviceType.ELECTROMAGNETIC_FLOWMETER, "xc02-tb",    DeviceUse.TERMINAL, 6),
            new DeviceSpec("XC02-PA",   "西城-压力A",   DeviceType.PRESSURE_METER,            "xc02-pr-a",  DeviceUse.GENERAL, null),
            new DeviceSpec("XC02-PB",   "西城-压力B",   DeviceType.PRESSURE_METER,            "xc02-pr-b",  DeviceUse.GENERAL, null),
            new DeviceSpec("XC02-NO",   "西城-噪声仪",  DeviceType.NOISE_RECORDER,            "xc02-noise", DeviceUse.GENERAL, null),
            // 南城区
            new DeviceSpec("NC03-IN",   "南城-进水表",  DeviceType.ELECTROMAGNETIC_FLOWMETER, "nc03-in",    DeviceUse.INFLOW,  7),
            new DeviceSpec("NC03-TA",   "南城-末梢表A", DeviceType.ELECTROMAGNETIC_FLOWMETER, "nc03-ta",    DeviceUse.TERMINAL, 8),
            new DeviceSpec("NC03-TB",   "南城-末梢表B", DeviceType.ELECTROMAGNETIC_FLOWMETER, "nc03-tb",    DeviceUse.TERMINAL, 9),
            new DeviceSpec("NC03-PA",   "南城-压力A",   DeviceType.PRESSURE_METER,            "nc03-pr-a",  DeviceUse.GENERAL, null),
            new DeviceSpec("NC03-PB",   "南城-压力B",   DeviceType.PRESSURE_METER,            "nc03-pr-b",  DeviceUse.GENERAL, null),
            new DeviceSpec("NC03-NO",   "南城-噪声仪",  DeviceType.NOISE_RECORDER,            "nc03-noise", DeviceUse.GENERAL, null)
    );
}
