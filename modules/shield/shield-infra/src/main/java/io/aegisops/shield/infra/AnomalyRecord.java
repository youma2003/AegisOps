package io.aegisops.shield.infra;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;

import java.time.Instant;
import java.util.UUID;

/**
 * History of a detected anomaly (table anomaly_record), saved when shield reads CriticalAnomalyDetectedEvent.
 *
 * @param anomalyId id given by the engine, e.g. {@code an-5521}
 * @param serverKey e.g. {@code web-01}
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
        Instant detectedAt,
        Instant resolvedAt) {

    public AnomalyRecord {
        Checks.notNull(id, "id");
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notBlank(serverKey, "serverKey");
        Checks.notNull(type, "type");
        Checks.notNull(severity, "severity");
        Checks.notNull(detectedAt, "detectedAt");
        Checks.isTrue(resolvedAt == null || !resolvedAt.isBefore(detectedAt), "resolvedAt must not be before detectedAt");
    }

    /** {@code true} until a remediation closes it. */
    public boolean isActive() {
        return resolvedAt == null;
    }

    /** The same anomaly, closed at {@code at}. */
    public AnomalyRecord resolve(Instant at) {
        return new AnomalyRecord(id, anomalyId, serverKey, type, severity, observedValue, threshold, detectedAt, at);
    }
}
