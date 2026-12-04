package io.aegisops.shield.engine.detect;

import java.util.Arrays;

/** The metrics a rule can watch, with their wire names (shield_engine.proto, ThresholdRule.metric). */
public enum EngineMetric {
    CPU_PERCENT("cpu_percent"),
    MEM_PERCENT("mem_percent"),
    LATENCY_MS("latency_ms"),
    ERROR_RATE("error_rate"),
    /** Requests per second of one source IP (TrafficSampleEvent): the DDoS metric. */
    RPS_PER_IP("rps_per_ip"),
    /** How fast memory grows, in percentage points per minute (least squares over the window): memory leaks. */
    MEM_SLOPE("mem_slope");

    private final String wire;

    EngineMetric(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** @throws IllegalArgumentException for an unknown name */
    public static EngineMetric fromWire(String wire) {
        return Arrays.stream(values()).filter(m -> m.wire.equals(wire)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown metric: " + wire));
    }
}
