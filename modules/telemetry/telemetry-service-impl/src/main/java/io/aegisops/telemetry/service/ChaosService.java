package io.aegisops.telemetry.service;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.dal.TelemetryEventPublisher;
import io.aegisops.telemetry.infra.ChaosRun;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.event.ChaosLifecyclePayload;
import io.aegisops.telemetry.service.crud.ChaosRunCrudService;
import io.aegisops.telemetry.service.crud.ChaosScenarioCrudService;
import io.aegisops.telemetry.service.crud.ServerCrudService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Business service for chaos: the catalogue, starting a scenario on the Go probe, stopping the chaos of a server.
 *
 * <p>Rule: at most one RUNNING chaos per server (StopChaos names a server, so it must be unambiguous). It is checked
 * before calling the probe, so no orphan chaos is started. Events go to aegis.chaos.lifecycle; the scenario is
 * named by its name in the event (readable, unique), the server by its key.
 */
@Service
@Transactional
public class ChaosService {

    private final ChaosScenarioCrudService scenarios;
    private final ChaosRunCrudService runs;
    private final ServerCrudService servers;
    private final ProbeGateway probe;
    private final TelemetryEventPublisher events;
    private final Clock clock;

    @Autowired
    public ChaosService(ChaosScenarioCrudService scenarios, ChaosRunCrudService runs, ServerCrudService servers,
                        ProbeGateway probe, TelemetryEventPublisher events) {
        this(scenarios, runs, servers, probe, events, Clock.systemUTC());
    }

    /** For tests: a fixed clock. */
    ChaosService(ChaosScenarioCrudService scenarios, ChaosRunCrudService runs, ServerCrudService servers,
                 ProbeGateway probe, TelemetryEventPublisher events, Clock clock) {
        this.scenarios = scenarios;
        this.runs = runs;
        this.servers = servers;
        this.probe = probe;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ChaosScenarioView> listScenarios() {
        Map<UUID, String> keys = servers.findAll().stream().collect(Collectors.toMap(Server::id, Server::serverKey));
        return scenarios.findAll().stream()
                .map(s -> new ChaosScenarioView(s.name(), s.type(), s.intensity(), s.durationS(),
                        keys.get(s.targetServerId()), s.attackerIps()))
                .toList();
    }

    /**
     * Unknown scenario: 404. The target server already has a RUNNING chaos: 409 chaos-already-running, and the probe
     * is not called. If storing the run fails after the probe started it, the chaos is stopped on the probe again.
     */
    public ChaosRunView startChaos(StartChaosCommand command) {
        ChaosScenario scenario = scenarios.getByName(command.scenarioName());
        Server target = servers.getById(scenario.targetServerId());
        activeChaosOn(target).ifPresent(active -> {
            throw new ConflictException(ChaosRun.ALREADY_RUNNING, target.serverKey() + " already has a RUNNING chaos ("
                    + active.scenario().name() + ", " + active.run().chaosId() + ")");
        });

        String chaosId = probe.startChaos(scenario, target.serverKey());
        ChaosRun run = ChaosRun.started(scenario.id(), chaosId, command.startedBy(), clock.instant());
        try {
            runs.add(run);
        } catch (RuntimeException e) {
            stopOnProbeQuietly(chaosId, e);
            throw e;
        }
        events.chaosInjected(payload(scenario, target, run));
        return view(scenario, run);
    }

    /** Naturally idempotent: nothing running on the server = success, nothing to do. */
    public ActionOutcome stopChaos(String serverKey) {
        Server server = servers.getByKey(serverKey);
        Optional<ActiveChaos> active = activeChaosOn(server);
        if (active.isEmpty()) {
            return new ActionOutcome(true, "No chaos running on " + serverKey + ", nothing to do", UUID.randomUUID());
        }
        ProbeResult result = probe.stopChaos(active.get().run().chaosId());
        if (result.success()) {
            markStopped(server, active.get());
        }
        return new ActionOutcome(result.success(), result.message(), result.actionId());
    }

    /**
     * Called when the server was restarted: the probe cleared its chaos (a fresh process), so the stored run ends too.
     * Without this it would stay RUNNING and block every later chaos on the server. The probe is not called.
     */
    public void serverRestarted(Server server) {
        activeChaosOn(server).ifPresent(active -> markStopped(server, active));
    }

    private void markStopped(Server server, ActiveChaos active) {
        ChaosRun stopped = active.run().end(ChaosRunStatus.STOPPED, clock.instant());
        runs.update(stopped);
        events.chaosStopped(payload(active.scenario(), server, stopped));
    }

    /** The RUNNING run among the scenarios that target this server, if any. */
    private Optional<ActiveChaos> activeChaosOn(Server server) {
        for (ChaosScenario scenario : scenarios.findByTargetServerId(server.id())) {
            Optional<ChaosRun> run = runs.findActiveByScenarioId(scenario.id());
            if (run.isPresent()) {
                return Optional.of(new ActiveChaos(scenario, run.get()));
            }
        }
        return Optional.empty();
    }

    private void stopOnProbeQuietly(String chaosId, RuntimeException cause) {
        try {
            probe.stopChaos(chaosId);
        } catch (RuntimeException stopFailure) {
            cause.addSuppressed(stopFailure);
        }
    }

    private static ChaosLifecyclePayload payload(ChaosScenario scenario, Server server, ChaosRun run) {
        return new ChaosLifecyclePayload(run.chaosId(), scenario.name(), server.serverKey(), scenario.type(),
                scenario.intensity(), scenario.attackerIps(), run.startedBy());
    }

    private static ChaosRunView view(ChaosScenario scenario, ChaosRun run) {
        return new ChaosRunView(scenario.name(), run.chaosId(), run.status(), run.startedBy(), run.startedAt(),
                run.stoppedAt());
    }

    private record ActiveChaos(ChaosScenario scenario, ChaosRun run) {
    }
}
