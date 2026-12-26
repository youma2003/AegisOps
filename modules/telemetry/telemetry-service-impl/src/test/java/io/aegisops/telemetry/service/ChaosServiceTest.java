package io.aegisops.telemetry.service;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.dal.TelemetryEventPublisher;
import io.aegisops.telemetry.infra.ChaosRun;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.ChaosType;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.event.ChaosLifecyclePayload;
import io.aegisops.telemetry.service.crud.ChaosRunCrudService;
import io.aegisops.telemetry.service.crud.ChaosScenarioCrudService;
import io.aegisops.telemetry.service.crud.ServerCrudService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChaosServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

    @Mock ChaosScenarioCrudService scenarios;
    @Mock ChaosRunCrudService runs;
    @Mock ServerCrudService servers;
    @Mock ProbeGateway probe;
    @Mock TelemetryEventPublisher events;

    ChaosService service;

    private final Server web = new Server(UUID.randomUUID(), "web-01", "Web 01", "eu-west-1a", ServerStatus.UP, 20, 35);
    private final ChaosScenario ddos = new ChaosScenario(UUID.randomUUID(), "DDoS on web-01", ChaosType.DDOS_FLOOD,
            0.8, 60, web.id(), List.of("203.0.113.7", "198.51.100.23"));

    @BeforeEach
    void setUp() {
        service = new ChaosService(scenarios, runs, servers, probe, events, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void listScenarios_showsTheTargetServerKey() {
        when(servers.findAll()).thenReturn(List.of(web));
        when(scenarios.findAll()).thenReturn(List.of(ddos));

        assertThat(service.listScenarios()).singleElement().satisfies(v -> {
            assertThat(v.name()).isEqualTo("DDoS on web-01");
            assertThat(v.targetServerKey()).isEqualTo("web-01");
            assertThat(v.attackerIps()).containsExactly("203.0.113.7", "198.51.100.23");
        });
    }

    @Test
    void startChaos_callsTheProbe_storesTheRun_publishesChaosInjected() {
        givenScenarioAndTarget();
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.empty());
        when(probe.startChaos(ddos, "web-01")).thenReturn("c-91");

        ChaosRunView view = service.startChaos(new StartChaosCommand("DDoS on web-01", "alice"));

        assertThat(view).isEqualTo(new ChaosRunView("DDoS on web-01", "c-91", ChaosRunStatus.RUNNING, "alice", NOW, null));
        verify(runs).add(any(ChaosRun.class));
        verify(events).chaosInjected(new ChaosLifecyclePayload("c-91", "DDoS on web-01", "web-01",
                ChaosType.DDOS_FLOOD, 0.8, List.of("203.0.113.7", "198.51.100.23"), "alice"));
    }

    @Test
    void startChaos_serverAlreadyUnderChaos_isChaosAlreadyRunning_andTheProbeIsNotCalled() {
        givenScenarioAndTarget();
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id()))
                .thenReturn(Optional.of(ChaosRun.started(ddos.id(), "c-90", "bob", NOW)));

        assertThatThrownBy(() -> service.startChaos(new StartChaosCommand("DDoS on web-01", "alice")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.type()).isEqualTo(ChaosRun.ALREADY_RUNNING));
        verifyNoInteractions(probe, events);
    }

    @Test
    void startChaos_storingFails_theChaosIsStoppedOnTheProbeAgain() {
        givenScenarioAndTarget();
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.empty());
        when(probe.startChaos(ddos, "web-01")).thenReturn("c-91");
        doThrow(new IllegalStateException("db down")).when(runs).add(any());

        assertThatThrownBy(() -> service.startChaos(new StartChaosCommand("DDoS on web-01", "alice")))
                .isInstanceOf(IllegalStateException.class);
        verify(probe).stopChaos("c-91");
        verifyNoInteractions(events);
    }

    @Test
    void stopChaos_nothingRunning_isASuccess_withoutCallingTheProbe() {
        when(servers.getByKey("web-01")).thenReturn(web);
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.empty());

        ActionOutcome outcome = service.stopChaos("web-01");

        assertThat(outcome.success()).isTrue();
        verifyNoInteractions(probe, events);
    }

    @Test
    void stopChaos_running_stopsOnTheProbe_endsTheRun_publishesChaosStopped() {
        ChaosRun running = ChaosRun.started(ddos.id(), "c-91", "alice", NOW.minusSeconds(30));
        when(servers.getByKey("web-01")).thenReturn(web);
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.of(running));
        when(probe.stopChaos("c-91")).thenReturn(new ProbeResult(true, "c-91 stopped", UUID.randomUUID()));

        assertThat(service.stopChaos("web-01").success()).isTrue();

        ArgumentCaptor<ChaosRun> ended = ArgumentCaptor.forClass(ChaosRun.class);
        verify(runs).update(ended.capture());
        assertThat(ended.getValue().status()).isEqualTo(ChaosRunStatus.STOPPED);
        assertThat(ended.getValue().stoppedAt()).isEqualTo(NOW);
        verify(events).chaosStopped(any());
    }

    @Test
    void stopChaos_probeRefuses_theRunStaysRunning() {
        ChaosRun running = ChaosRun.started(ddos.id(), "c-91", "alice", NOW.minusSeconds(30));
        when(servers.getByKey("web-01")).thenReturn(web);
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.of(running));
        when(probe.stopChaos("c-91")).thenReturn(new ProbeResult(false, "refused", UUID.randomUUID()));

        assertThat(service.stopChaos("web-01").success()).isFalse();
        verify(runs, never()).update(any());
        verifyNoInteractions(events);
    }

    @Test
    void serverRestarted_endsTheRun_publishesChaosStopped_withoutCallingTheProbe() {
        ChaosRun running = ChaosRun.started(ddos.id(), "c-91", "alice", NOW.minusSeconds(30));
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.of(running));

        service.serverRestarted(web);

        verify(runs).update(running.end(ChaosRunStatus.STOPPED, NOW));
        verify(events).chaosStopped(any());
        verifyNoInteractions(probe);
    }

    @Test
    void serverRestarted_noChaosRunning_doesNothing() {
        when(scenarios.findByTargetServerId(web.id())).thenReturn(List.of(ddos));
        when(runs.findActiveByScenarioId(ddos.id())).thenReturn(Optional.empty());

        service.serverRestarted(web);

        verify(runs, never()).update(any());
        verifyNoInteractions(probe, events);
    }

    private void givenScenarioAndTarget() {
        when(scenarios.getByName("DDoS on web-01")).thenReturn(ddos);
        when(servers.getById(web.id())).thenReturn(web);
    }
}
