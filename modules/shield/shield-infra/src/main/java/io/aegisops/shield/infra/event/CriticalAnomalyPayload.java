package io.aegisops.shield.infra.event;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;

import java.time.Instant;
import java.util.List;

/**
 * Payload of CriticalAnomalyDetectedEvent on aegis.alerts.critical (events/schemas/critical-anomaly.schema.json).
 * Produced by the Quarkus engine, read by shield (history, audit) and commander (opens an incident).
 *
 * @param metric wire name of the metric, e.g. {@code rps_per_ip}
 */
public record CriticalAnomalyPayload(
        String anomalyId,
        String serverId,
        AnomalyType anomalyType,
        Severity severity,
        Instant detectedAt,
        String ruleId,
        String metric,
        double observedValue,
        double threshold,
        Integer windowSeconds,
        List<String> suspectIps) {

    public CriticalAnomalyPayload {
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notBlank(serverId, "serverId");
        Checks.notNull(anomalyType, "anomalyType");
        Checks.notNull(severity, "severity");
        Checks.notNull(detectedAt, "detectedAt");
        Checks.notBlank(ruleId, "ruleId");
        Checks.notBlank(metric, "metric");
        suspectIps = Checks.ipList(suspectIps, "suspectIps");
    }
}
