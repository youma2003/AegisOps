package io.aegisops.commander.infra;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;

import java.time.Instant;
import java.util.UUID;

/**
 * An incident opened from a critical anomaly (table incident). One anomaly gives at most one incident.
 *
 * @param resolvedAt set when the incident reaches a terminal status
 */
public record Incident(
        UUID id,
        String anomalyId,
        String serverKey,
        AnomalyType type,
        Severity severity,
        IncidentStatus status,
        Instant openedAt,
        Instant resolvedAt) {

    public static final ErrorType INVALID_TRANSITION =
            new ErrorType("incident-invalid-transition", "Invalid incident transition", 409);

    public Incident {
        Checks.notNull(id, "id");
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notBlank(serverKey, "serverKey");
        Checks.notNull(type, "type");
        Checks.notNull(severity, "severity");
        Checks.notNull(status, "status");
        Checks.notNull(openedAt, "openedAt");
        Checks.isTrue(status.isTerminal() == (resolvedAt != null),
                "resolvedAt must be set exactly when the incident is closed");
    }

    public static Incident open(String anomalyId, String serverKey, AnomalyType type, Severity severity, Instant now) {
        return new Incident(UUID.randomUUID(), anomalyId, serverKey, type, severity, IncidentStatus.DETECTED, now, null);
    }

    /** Moves to {@code target}, or throws a 409 if the state machine does not allow it. */
    public Incident moveTo(IncidentStatus target, Instant now) {
        if (!status.canMoveTo(target)) {
            throw new ConflictException(INVALID_TRANSITION,
                    "Incident " + id + " cannot go from " + status + " to " + target);
        }
        return new Incident(id, anomalyId, serverKey, type, severity, target, openedAt,
                target.isTerminal() ? now : null);
    }

    public boolean isClosed() {
        return status.isTerminal();
    }
}
