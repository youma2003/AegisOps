package io.aegisops.commander.infra;

/** {@code status} of AutoRemediationCompletedEvent (events/schemas/remediation-completed.schema.json). */
public enum RemediationOutcome {
    RESOLVED, FAILED, COMPENSATED, ESCALATED
}
