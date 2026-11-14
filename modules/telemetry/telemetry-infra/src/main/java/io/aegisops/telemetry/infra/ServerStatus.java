package io.aegisops.telemetry.infra;

/** Health of a server. Same values as {@code status} in MetricSample (common.proto) and TelemetryMetricEvent. */
public enum ServerStatus {
    UP, DEGRADED, DOWN, ISOLATED;

    /** An isolated or down server must not receive traffic. */
    public boolean receivesTraffic() {
        return this == UP || this == DEGRADED;
    }
}
