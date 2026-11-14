package io.aegisops.telemetry.infra;

/** Life of one chaos run (table chaos_run). */
public enum ChaosRunStatus {
    /** Started on the probe, not stopped yet. */
    RUNNING,
    /** Stopped by a user or by the commander (StopChaos). */
    STOPPED,
    /** Its duration ran out on the probe. */
    FINISHED,
    /** The probe refused or lost it. */
    FAILED;

    public boolean isActive() {
        return this == RUNNING;
    }
}
