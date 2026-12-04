package io.aegisops.shield.engine.detect;

import java.time.Instant;

/** One TelemetryMetricEvent: a server's health at {@code at} (every 500 ms per server). */
public record MetricSample(String serverId, Instant at, double cpuPercent, double memPercent, double latencyMs,
                           double errorRate, long requestsPerSec, String status, String traceId) {

    double value(EngineMetric metric) {
        return switch (metric) {
            case CPU_PERCENT -> cpuPercent;
            case MEM_PERCENT, MEM_SLOPE -> memPercent;
            case LATENCY_MS -> latencyMs;
            case ERROR_RATE -> errorRate;
            case RPS_PER_IP -> throw new IllegalArgumentException("rps_per_ip comes from traffic samples");
        };
    }
}
