package io.aegisops.commander.infra;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * State machine of an incident (remediation saga, contracts figure 4).
 * <pre>
 * DETECTED → DIAGNOSING → PLANNED → REMEDIATING → VERIFYING → RESOLVED
 *                 │           │          │            │
 *                 │           └→ AWAITING_APPROVAL (CRITICAL and confidence &lt; 0.7)
 *                 │                  ├→ REMEDIATING (approved)
 *                 │                  └→ ESCALATED   (rejected)
 *                 └→ ESCALATED (no runbook matches)
 * REMEDIATING / VERIFYING → COMPENSATING (step or verify failed) → COMPENSATED | FAILED
 * FAILED → ESCALATED
 * </pre>
 */
public enum IncidentStatus {
    DETECTED,
    DIAGNOSING,
    PLANNED,
    AWAITING_APPROVAL,
    REMEDIATING,
    VERIFYING,
    COMPENSATING,
    RESOLVED,
    COMPENSATED,
    FAILED,
    ESCALATED;

    public Set<IncidentStatus> next() {
        return switch (this) {
            case DETECTED -> EnumSet.of(DIAGNOSING);
            case DIAGNOSING -> EnumSet.of(PLANNED, ESCALATED);
            case PLANNED -> EnumSet.of(AWAITING_APPROVAL, REMEDIATING);
            case AWAITING_APPROVAL -> EnumSet.of(REMEDIATING, ESCALATED);
            case REMEDIATING -> EnumSet.of(VERIFYING, COMPENSATING);
            case VERIFYING -> EnumSet.of(RESOLVED, COMPENSATING);
            case COMPENSATING -> EnumSet.of(COMPENSATED, FAILED);
            case FAILED -> EnumSet.of(ESCALATED);
            case RESOLVED, COMPENSATED, ESCALATED -> EnumSet.noneOf(IncidentStatus.class);
        };
    }

    public boolean canMoveTo(IncidentStatus target) {
        return next().contains(target);
    }

    /** No more transitions: the incident is closed. */
    public boolean isTerminal() {
        return next().isEmpty();
    }

    /**
     * The status to report in AutoRemediationCompletedEvent when the saga stops here.
     * Note: FAILED is not terminal (it can still be ESCALATED), so the service decides whether to
     * publish FAILED or wait for ESCALATED. To agree on with M3.
     */
    public Optional<RemediationOutcome> outcome() {
        return switch (this) {
            case RESOLVED -> Optional.of(RemediationOutcome.RESOLVED);
            case COMPENSATED -> Optional.of(RemediationOutcome.COMPENSATED);
            case FAILED -> Optional.of(RemediationOutcome.FAILED);
            case ESCALATED -> Optional.of(RemediationOutcome.ESCALATED);
            default -> Optional.empty();
        };
    }
}
