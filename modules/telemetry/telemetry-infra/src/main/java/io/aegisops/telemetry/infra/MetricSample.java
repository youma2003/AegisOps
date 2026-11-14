package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.time.Instant;

/**
 * Live metrics of one server at one moment. Same fields as {@code MetricSample} in common.proto.
 * Not stored in the database: read from the probe (GetSnapshot) and returned by the facade.
 *
 * @param serverId     the server key, e.g. {@code web-01}
 * @param latencyMs    p95 over the last tick
 * @param errorRate    0..1
 */
public record MetricSample(
        String serverId,
        Instant timestamp,
        double cpuPercent,
        double memPercent,
        double latencyMs,
        double errorRate,
        int requestsPerSec,
        ServerStatus status) {

    public MetricSample {
        Checks.notBlank(serverId, "serverId");
        Checks.notNull(timestamp, "timestamp");
        Checks.inRange(cpuPercent, 0, 100, "cpuPercent");
        Checks.inRange(memPercent, 0, 100, "memPercent");
        Checks.isTrue(latencyMs >= 0, "latencyMs must be >= 0");
        Checks.inRange(errorRate, 0, 1, "errorRate");
        Checks.notNegative(requestsPerSec, "requestsPerSec");
        Checks.notNull(status, "status");
    }
}
