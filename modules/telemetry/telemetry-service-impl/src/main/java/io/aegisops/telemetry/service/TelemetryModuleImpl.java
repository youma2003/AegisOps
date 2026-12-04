package io.aegisops.telemetry.service;

import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.MetricSample;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The telemetry facade, local implementation: every method delegates to a business service, no logic here
 * (whitepaper: the module implementation aggregates by delegation). Transactions belong to the services.
 */
@Service
public class TelemetryModuleImpl implements TelemetryModule {

    private final ServerService servers;
    private final ChaosService chaos;

    public TelemetryModuleImpl(ServerService servers, ChaosService chaos) {
        this.servers = servers;
        this.chaos = chaos;
    }

    @Override
    public List<ServerView> listServers() {
        return servers.listServers();
    }

    @Override
    public ServerView getServer(String serverKey) {
        return servers.getServer(serverKey);
    }

    @Override
    public MetricSample getLiveMetrics(String serverKey) {
        return servers.getLiveMetrics(serverKey);
    }

    @Override
    public ActionOutcome isolateServer(RemediationCommand command) {
        return servers.isolate(command);
    }

    @Override
    public ActionOutcome reintegrateServer(RemediationCommand command) {
        return servers.reintegrate(command);
    }

    @Override
    public ActionOutcome restartServer(RemediationCommand command) {
        return servers.restart(command);
    }

    @Override
    public ActionOutcome stopChaos(String serverKey) {
        return chaos.stopChaos(serverKey);
    }

    @Override
    public List<ChaosScenarioView> listChaosScenarios() {
        return chaos.listScenarios();
    }

    @Override
    public ChaosRunView startChaos(StartChaosCommand command) {
        return chaos.startChaos(command);
    }
}
