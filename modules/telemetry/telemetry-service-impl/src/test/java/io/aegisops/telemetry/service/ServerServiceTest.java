package io.aegisops.telemetry.service;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.dal.ProbeUnavailableException;
import io.aegisops.telemetry.infra.LinkType;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.ProcessedRequest;
import io.aegisops.telemetry.infra.RemediationOperation;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.ServerStatusChange;
import io.aegisops.telemetry.infra.TopologyLink;
import io.aegisops.telemetry.service.crud.ProcessedRequestCrudService;
import io.aegisops.telemetry.service.crud.ServerCrudService;
import io.aegisops.telemetry.service.crud.ServerStatusHistoryCrudService;
import io.aegisops.telemetry.service.crud.TopologyLinkCrudService;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ServerServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:01:00Z");
    private static final UUID INCIDENT = UUID.randomUUID();

    @Mock ServerCrudService servers;
    @Mock TopologyLinkCrudService links;
    @Mock ServerStatusHistoryCrudService history;
    @Mock ProcessedRequestCrudService processed;
    @Mock ProbeGateway probe;
    @Mock ChaosService chaos;

    ServerService service;

    @BeforeEach
    void setUp() {
        service = new ServerService(servers, links, history, processed, probe, chaos, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void listServers_neighboursComeFromBothDirectionsOfTheLinks() {
        Server web = server("web-01", ServerStatus.UP);
        Server db = server("db-01", ServerStatus.UP);
        Server lb = server("lb-01", ServerStatus.UP);
        when(servers.findAll()).thenReturn(List.of(web, db, lb));
        when(links.findAll()).thenReturn(List.of(
                new TopologyLink(UUID.randomUUID(), web.id(), db.id(), LinkType.DB),
                new TopologyLink(UUID.randomUUID(), lb.id(), web.id(), LinkType.HTTP)));

        assertThat(service.listServers())
                .anySatisfy(v -> {
                    assertThat(v.serverKey()).isEqualTo("web-01");
                    assertThat(v.neighbours()).containsExactly("db-01", "lb-01");
                })
                .anySatisfy(v -> {
                    assertThat(v.serverKey()).isEqualTo("db-01");
                    assertThat(v.neighbours()).containsExactly("web-01");
                });
    }

    @Test
    void isolate_firstTime_callsTheProbe_changesStatus_writesHistory_storesOutcome() {
        Server web = server("web-01", ServerStatus.UP);
        UUID probeAction = UUID.randomUUID();
        when(processed.findByKey("inc-1")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(web);
        when(probe.setIsolation("web-01", true, "DDoS detected"))
                .thenReturn(new ProbeResult(true, "web-01 isolated", probeAction));

        ActionOutcome outcome = service.isolate(command("inc-1"));

        assertThat(outcome).isEqualTo(new ActionOutcome(true, "web-01 isolated", probeAction));
        verify(servers).update(web.withStatus(ServerStatus.ISOLATED));
        ArgumentCaptor<ServerStatusChange> line = ArgumentCaptor.forClass(ServerStatusChange.class);
        verify(history).append(line.capture());
        assertThat(line.getValue().oldStatus()).isEqualTo(ServerStatus.UP);
        assertThat(line.getValue().newStatus()).isEqualTo(ServerStatus.ISOLATED);
        assertThat(line.getValue().incidentId()).isEqualTo(INCIDENT);
        assertThat(line.getValue().changedAt()).isEqualTo(NOW);
        verify(processed).append(new ProcessedRequest("inc-1", RemediationOperation.ISOLATE, "web-01",
                true, "web-01 isolated", probeAction, NOW));
    }

    @Test
    void isolate_sameKeyAgain_returnsTheFirstOutcome_andDoesNothing() {
        UUID firstAction = UUID.randomUUID();
        when(processed.findByKey("inc-1")).thenReturn(Optional.of(new ProcessedRequest("inc-1",
                RemediationOperation.ISOLATE, "web-01", true, "web-01 isolated", firstAction, NOW)));

        ActionOutcome outcome = service.isolate(command("inc-1"));

        assertThat(outcome).isEqualTo(new ActionOutcome(true, "web-01 isolated", firstAction));
        verifyNoInteractions(probe, servers, history);
        verify(processed, never()).append(any());
    }

    @Test
    void sameKeyForAnotherAction_isAConflict() {
        when(processed.findByKey("inc-1")).thenReturn(Optional.of(new ProcessedRequest("inc-1",
                RemediationOperation.ISOLATE, "web-01", true, "web-01 isolated", UUID.randomUUID(), NOW)));

        assertThatThrownBy(() -> service.restart(command("inc-1"))).isInstanceOf(ConflictException.class);
        verifyNoInteractions(probe);
    }

    @Test
    void isolate_probeRefuses_statusUnchanged_noHistory_refusalIsStored() {
        Server web = server("web-01", ServerStatus.UP);
        when(processed.findByKey("inc-1")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(web);
        when(probe.setIsolation(anyString(), anyBoolean(), anyString()))
                .thenReturn(new ProbeResult(false, "unknown server web-01", UUID.randomUUID()));

        ActionOutcome outcome = service.isolate(command("inc-1"));

        assertThat(outcome.success()).isFalse();
        verify(servers, never()).update(any());
        verify(history, never()).append(any());
        verify(processed).append(any());
    }

    @Test
    void isolate_alreadyIsolated_isASuccess_withoutCallingTheProbe() {
        when(processed.findByKey("inc-1")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(server("web-01", ServerStatus.ISOLATED));

        assertThat(service.isolate(command("inc-1")).success()).isTrue();
        verifyNoInteractions(probe, history);
    }

    @Test
    void restart_writesDownThenUp() {
        Server web = server("web-01", ServerStatus.DEGRADED);
        when(processed.findByKey("inc-2")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(web);
        when(probe.restartServer("web-01")).thenReturn(new ProbeResult(true, "restarted", UUID.randomUUID()));

        service.restart(command("inc-2"));

        ArgumentCaptor<ServerStatusChange> lines = ArgumentCaptor.forClass(ServerStatusChange.class);
        verify(history, times(2)).append(lines.capture());
        assertThat(lines.getAllValues()).extracting(ServerStatusChange::oldStatus, ServerStatusChange::newStatus)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(ServerStatus.DEGRADED, ServerStatus.DOWN),
                        org.assertj.core.groups.Tuple.tuple(ServerStatus.DOWN, ServerStatus.UP));
    }

    @Test
    void restart_endsTheChaosOfTheServer() {
        Server web = server("web-01", ServerStatus.ISOLATED);
        when(processed.findByKey("inc-2")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(web);
        when(probe.restartServer("web-01")).thenReturn(new ProbeResult(true, "restarted", UUID.randomUUID()));

        service.restart(command("inc-2"));

        verify(chaos).serverRestarted(web);
    }

    @Test
    void restart_probeRefuses_theChaosIsLeftAsItIs() {
        when(processed.findByKey("inc-2")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(server("web-01", ServerStatus.UP));
        when(probe.restartServer("web-01")).thenReturn(new ProbeResult(false, "refused", UUID.randomUUID()));

        assertThat(service.restart(command("inc-2")).success()).isFalse();
        verifyNoInteractions(chaos);
    }

    @Test
    void probeUnreachable_propagates_andNothingIsStored_soARetryCanWork() {
        when(processed.findByKey("inc-1")).thenReturn(Optional.empty());
        when(servers.getByKey("web-01")).thenReturn(server("web-01", ServerStatus.UP));
        when(probe.setIsolation(anyString(), anyBoolean(), anyString()))
                .thenThrow(new ProbeUnavailableException("probe down", null));

        assertThatThrownBy(() -> service.isolate(command("inc-1"))).isInstanceOf(ProbeUnavailableException.class);
        verify(processed, never()).append(any());
        verify(history, never()).append(any());
    }

    private static RemediationCommand command(String key) {
        return new RemediationCommand("web-01", INCIDENT, "DDoS detected", key);
    }

    private static Server server(String key, ServerStatus status) {
        return new Server(UUID.randomUUID(), key, "Server " + key, "eu-west-1a", status, 20.0, 35.0);
    }
}
