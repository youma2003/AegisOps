package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;

import java.time.Instant;
import java.util.UUID;

/**
 * One execution of a scenario (table chaos_run).
 *
 * @param chaosId   handle returned by the Go probe ({@code ChaosHandle.chaos_id}), e.g. {@code c-91}
 * @param stoppedAt {@code null} while the run is active
 */
public record ChaosRun(
        UUID id,
        UUID scenarioId,
        String chaosId,
        ChaosRunStatus status,
        String startedBy,
        Instant startedAt,
        Instant stoppedAt) {

    /** 409 when a scenario (or a probe handle) already has a RUNNING run. */
    public static final ErrorType ALREADY_RUNNING =
            new ErrorType("chaos-already-running", "Chaos already running", 409);

    public ChaosRun {
        Checks.notNull(id, "id");
        Checks.notNull(scenarioId, "scenarioId");
        Checks.notBlank(chaosId, "chaosId");
        Checks.notNull(status, "status");
        Checks.notBlank(startedBy, "startedBy");
        Checks.notNull(startedAt, "startedAt");
        Checks.isTrue(status.isActive() == (stoppedAt == null),
                "stoppedAt must be set exactly when the run is no longer RUNNING");
        Checks.isTrue(stoppedAt == null || !stoppedAt.isBefore(startedAt), "stoppedAt cannot be before startedAt");
    }

    public static ChaosRun started(UUID scenarioId, String chaosId, String startedBy, Instant now) {
        return new ChaosRun(UUID.randomUUID(), scenarioId, chaosId, ChaosRunStatus.RUNNING, startedBy, now, null);
    }

    public boolean isActive() {
        return status.isActive();
    }

    /** Ends the run with STOPPED, FINISHED or FAILED. */
    public ChaosRun end(ChaosRunStatus endStatus, Instant now) {
        if (!isActive()) {
            throw new ConflictException("Chaos run " + chaosId + " is already " + status);
        }
        Checks.isTrue(!endStatus.isActive(), "end status cannot be RUNNING");
        return new ChaosRun(id, scenarioId, chaosId, endStatus, startedBy, startedAt, now);
    }
}
