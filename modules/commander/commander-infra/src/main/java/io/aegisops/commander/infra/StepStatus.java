package io.aegisops.commander.infra;

/** State of one remediation step (column remediation_step.status). */
public enum StepStatus {
    PENDING, RUNNING, DONE, FAILED, COMPENSATED, SKIPPED
}
