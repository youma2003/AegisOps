package io.aegisops.telemetry.api;

import io.aegisops.core.infra.Checks;
import io.aegisops.telemetry.infra.ChaosRunStatus;

import java.time.Instant;

/**
 * One execution of a chaos scenario as seen from outside the module.
 *
 * <p>Differs from {@link io.aegisops.telemetry.infra.ChaosRun}: no database UUIDs; the scenario is its name.
 *
 * @param chaosId   handle returned by the Go probe, e.g. {@code c-91}
 * @param stoppedAt {@code null} while the run is RUNNING
 */
public record ChaosRunView(
        String scenarioName,
        String chaosId,
        ChaosRunStatus status,
        String startedBy,
        Instant startedAt,
        Instant stoppedAt) {

    public ChaosRunView {
        Checks.notBlank(scenarioName, "scenarioName");
        Checks.notBlank(chaosId, "chaosId");
        Checks.notNull(status, "status");
        Checks.notBlank(startedBy, "startedBy");
        Checks.notNull(startedAt, "startedAt");
        Checks.isTrue(status.isActive() == (stoppedAt == null),
                "stoppedAt must be set exactly when the run is no longer RUNNING");
    }
}
