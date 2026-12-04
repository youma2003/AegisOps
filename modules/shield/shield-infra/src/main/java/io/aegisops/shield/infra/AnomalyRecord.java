package io.aegisops.shield.infra;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * History of a detected anomaly (table anomaly_record), saved when shield reads CriticalAnomalyDetectedEvent.
 *
 * @param anomalyId  id given by the engine, e.g. {@code an-5521}
 * @param serverKey  e.g. {@code web-01}
 * @param suspectIps the IPs the engine blamed (table anomaly_suspect_ip); empty when none. Used by
 *                   GetIpReputation to count an IP's anomalies
 * @param resolvedAt when aegis.remediation.completed closed it, or {@code null} while it is still active
 */
public record AnomalyRecord(
        UUID id,
        String anomalyId,
        String serverKey,
        AnomalyType type,
        Severity severity,
        double observedValue,
        double threshold,
        List<String> suspectIps,
        Instant detectedAt,
        Instant resolvedAt) {

    public AnomalyRecord {
        Checks.notNull(id, "id");
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notBlank(serverKey, "serverKey");
        Checks.notNull(type, "type");
        Checks.notNull(severity, "severity");
        suspectIps = Checks.ipList(suspectIps, "suspectIps");
        Checks.notNull(detectedAt, "detectedAt");
        Checks.isTrue(resolvedAt == null || !resolvedAt.isBefore(detectedAt), "resolvedAt must not be before detectedAt");
    }

    /** A new, still active record for an event read from aegis.alerts.critical. */
    public static AnomalyRecord of(CriticalAnomalyPayload event) {
        return new AnomalyRecord(UUID.randomUUID(), event.anomalyId(), event.serverId(), event.anomalyType(),
                event.severity(), event.observedValue(), event.threshold(), event.suspectIps(), event.detectedAt(), null);
    }

    /** {@code true} until a remediation closes it. */
    public boolean isActive() {
        return resolvedAt == null;
    }

    /** The same anomaly, closed at {@code at}. */
    public AnomalyRecord resolve(Instant at) {
        return new AnomalyRecord(id, anomalyId, serverKey, type, severity, observedValue, threshold, suspectIps,
                detectedAt, at);
    }
}
