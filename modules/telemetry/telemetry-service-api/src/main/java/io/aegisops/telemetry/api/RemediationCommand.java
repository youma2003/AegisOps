package io.aegisops.telemetry.api;

import io.aegisops.core.infra.Checks;

import java.util.UUID;

/**
 * Input of the remediation actions (isolate, reintegrate, restart). Same fields as
 * {@code RemediationRequest} in infra_control.proto.
 *
 * @param serverKey      the server to act on, e.g. {@code web-01} (never the database UUID)
 * @param incidentId     commander's incident that caused the action; stored in the status history for the audit trail
 * @param reason         readable text for logs, history and the post-mortem
 * @param idempotencyKey incidentId + step order; the same key twice = the action is executed once
 */
public record RemediationCommand(
        String serverKey,
        UUID incidentId,
        String reason,
        String idempotencyKey) {

    public RemediationCommand {
        Checks.notBlank(serverKey, "serverKey");
        Checks.notNull(incidentId, "incidentId");
        Checks.notBlank(reason, "reason");
        Checks.notBlank(idempotencyKey, "idempotencyKey");
    }
}
