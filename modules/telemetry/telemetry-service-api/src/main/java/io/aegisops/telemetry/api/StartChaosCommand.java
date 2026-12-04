package io.aegisops.telemetry.api;

import io.aegisops.core.infra.Checks;

/**
 * Input of {@link TelemetryModule#startChaos}: which scenario of the catalogue to run, and who asks.
 *
 * @param scenarioName e.g. {@code "DDoS on web-01"} (never the database UUID)
 * @param startedBy    the user from the dashboard's authentication, kept in the run's history
 */
public record StartChaosCommand(String scenarioName, String startedBy) {

    public StartChaosCommand {
        Checks.notBlank(scenarioName, "scenarioName");
        Checks.notBlank(startedBy, "startedBy");
    }
}
