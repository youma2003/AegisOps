package io.aegisops.telemetry.api;

import io.aegisops.core.infra.Checks;

import java.util.UUID;

/**
 * Result of an action. Same fields as {@code ActionResult} in common.proto.
 *
 * <p>{@code success=false} means "we tried and it failed" (e.g. the probe refused). Problems that prevent
 * even trying (unknown server, invalid input) are exceptions instead, not an outcome.
 *
 * @param message  readable result, for logs and the AI agent
 * @param actionId UUID of this action, echoed in logs and audit
 */
public record ActionOutcome(
        boolean success,
        String message,
        UUID actionId) {

    public ActionOutcome {
        Checks.notBlank(message, "message");
        Checks.notNull(actionId, "actionId");
    }
}
