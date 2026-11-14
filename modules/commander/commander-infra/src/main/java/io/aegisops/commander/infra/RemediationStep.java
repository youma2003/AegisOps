package io.aegisops.commander.infra;

import io.aegisops.core.infra.Checks;

import java.util.UUID;

/**
 * One step of the remediation saga (table remediation_step).
 *
 * @param target             what the action applies to: an IP for BLOCK_IP, a server key for ISOLATE...
 * @param compensationAction the undo action, or {@code null} if the step cannot be undone
 * @param idempotencyKey     sent with the gRPC call so a retry is executed only once
 */
public record RemediationStep(
        UUID id,
        UUID incidentId,
        int stepOrder,
        ActionType action,
        String target,
        StepStatus status,
        ActionType compensationAction,
        int attempts,
        String idempotencyKey) {

    public RemediationStep {
        Checks.notNull(id, "id");
        Checks.notNull(incidentId, "incidentId");
        Checks.positive(stepOrder, "stepOrder");
        Checks.notNull(action, "action");
        Checks.notBlank(target, "target");
        Checks.notNull(status, "status");
        Checks.isTrue(compensationAction == action.compensation().orElse(null),
                "compensationAction of " + action + " must be " + action.compensation().orElse(null));
        Checks.notNegative(attempts, "attempts");
        Checks.notBlank(idempotencyKey, "idempotencyKey");
    }

    /** A new PENDING step, with its compensation and idempotency key filled in. */
    public static RemediationStep planned(UUID incidentId, int stepOrder, ActionType action, String target) {
        return new RemediationStep(UUID.randomUUID(), incidentId, stepOrder, action, target, StepStatus.PENDING,
                action.compensation().orElse(null), 0, idempotencyKey(incidentId, stepOrder));
    }

    /** Contract rule: incidentId + step order. The same key twice is executed once. */
    public static String idempotencyKey(UUID incidentId, int stepOrder) {
        return incidentId + "-" + stepOrder;
    }

    public RemediationStep withStatus(StepStatus newStatus) {
        return new RemediationStep(id, incidentId, stepOrder, action, target, newStatus, compensationAction,
                attempts, idempotencyKey);
    }

    public RemediationStep withAttempt() {
        return new RemediationStep(id, incidentId, stepOrder, action, target, status, compensationAction,
                attempts + 1, idempotencyKey);
    }

    /** Only a step that was done and has an undo action needs compensation. */
    public boolean needsCompensation() {
        return status == StepStatus.DONE && compensationAction != null;
    }
}
