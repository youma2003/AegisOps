package io.aegisops.commander.infra.event;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.DecidedBy;
import io.aegisops.commander.infra.RemediationOutcome;
import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.List;

/**
 * Payload of AutoRemediationCompletedEvent on aegis.remediation.completed
 * (events/schemas/remediation-completed.schema.json). Produced by commander, read by telemetry and shield.
 */
public record RemediationCompletedPayload(
        String incidentId,
        String anomalyId,
        String serverId,
        RemediationOutcome status,
        String rootCause,
        String runbookId,
        DecidedBy decidedBy,
        List<Action> actions,
        Long durationMs) {

    public RemediationCompletedPayload {
        Checks.notBlank(incidentId, "incidentId");
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notBlank(serverId, "serverId");
        Checks.notNull(status, "status");
        Checks.notNull(decidedBy, "decidedBy");
        actions = Checks.listOf(actions, "actions");
    }

    /** One executed action, e.g. {@code { "order": 1, "type": "BLOCK_IP", "target": "203.0.113.7", "result": "OK" }}. */
    public record Action(int order, ActionType type, String target, String result, Instant at) {

        public Action {
            Checks.positive(order, "order");
            Checks.notNull(type, "type");
            Checks.notBlank(target, "target");
            Checks.notBlank(result, "result");
        }
    }
}
