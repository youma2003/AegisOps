package io.aegisops.shield.infra;

import io.aegisops.core.infra.error.ValidationException;

/** What a threshold rule watches. {@link #wire()} is the value used in shield_engine.proto and the events. */
public enum Metric {
    CPU_PERCENT("cpu_percent"),
    MEM_PERCENT("mem_percent"),
    LATENCY_MS("latency_ms"),
    ERROR_RATE("error_rate"),
    RPS_PER_IP("rps_per_ip"),
    MEM_SLOPE("mem_slope");

    private final String wire;

    Metric(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public static Metric fromWire(String value) {
        for (Metric m : values()) {
            if (m.wire.equals(value)) {
                return m;
            }
        }
        throw new ValidationException("unknown metric " + value);
    }
}
