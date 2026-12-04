package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.UUID;

/**
 * A remediation request already executed, kept so that a retry with the same idempotency key does nothing twice
 * and returns the first outcome (table processed_request). Same design as shield's processed_request.
 *
 * <p>Holds the fields of the facade's ActionOutcome ({@code success}, {@code message}, {@code actionId}), because
 * infra cannot depend on the facade.
 *
 * @param idempotencyKey commander's key, incidentId + step order (e.g. {@code 4f…-2})
 * @param serverKey      the server the action was on, e.g. {@code web-01}
 */
public record ProcessedRequest(
        String idempotencyKey,
        RemediationOperation operation,
        String serverKey,
        boolean success,
        String message,
        UUID actionId,
        Instant createdAt) {

    public ProcessedRequest {
        Checks.notBlank(idempotencyKey, "idempotencyKey");
        Checks.isTrue(idempotencyKey.length() <= 128, "idempotencyKey is longer than 128 characters");
        Checks.notNull(operation, "operation");
        Checks.notBlank(serverKey, "serverKey");
        Checks.notBlank(message, "message");
        Checks.notNull(actionId, "actionId");
        Checks.notNull(createdAt, "createdAt");
    }

    /** True if this stored request is the same action as a new one with the same key (else the key was reused). */
    public boolean sameActionAs(RemediationOperation otherOperation, String otherServerKey) {
        return operation == otherOperation && serverKey.equals(otherServerKey);
    }
}
