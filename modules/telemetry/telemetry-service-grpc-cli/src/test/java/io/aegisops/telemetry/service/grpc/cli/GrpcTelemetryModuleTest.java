package io.aegisops.telemetry.service.grpc.cli;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.proto.v1.InfraControlServiceGrpc;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.ws.grpc.GrpcServerInterceptors;
import io.aegisops.telemetry.ws.grpc.InfraControlGrpcService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Round trip, as commander will live it: client facade → gRPC (token, trace id) → real telemetry-ws-grpc server →
 * a mocked telemetry facade, and the answers or exceptions all the way back.
 */
class GrpcTelemetryModuleTest {

    private static final String TOKEN = "shared-token";
    private static final UUID INCIDENT = UUID.fromString("2b0d6f3e-1111-4000-8000-000000000001");

    private final TelemetryModule telemetryApp = mock(TelemetryModule.class);
    private Server server;
    private ManagedChannel channel;
    private TelemetryModule remote;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(ServerInterceptors.intercept(new InfraControlGrpcService(telemetryApp),
                        GrpcServerInterceptors.internalToken(TOKEN), GrpcServerInterceptors.traceId()))
                .build().start();
        remote = client(name, TOKEN);
    }

    @AfterEach
    void stop() {
        MDC.clear();
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void servers_andLiveMetrics_comeBackAsTheSameRecords() {
        ServerView web = new ServerView("web-01", "Web 01", "eu-west-1a", ServerStatus.DEGRADED, List.of("db-01"));
        MetricSample m = new MetricSample("web-01", Instant.ofEpochMilli(1_700_000_000_000L), 72, 41, 1240, 0.24,
                1750, ServerStatus.DEGRADED);
        when(telemetryApp.listServers()).thenReturn(List.of(web));
        when(telemetryApp.getServer("web-01")).thenReturn(web);
        when(telemetryApp.getLiveMetrics("web-01")).thenReturn(m);

        assertThat(remote.listServers()).containsExactly(web);
        assertThat(remote.getServer("web-01")).isEqualTo(web);
        assertThat(remote.getLiveMetrics("web-01")).isEqualTo(m);
    }

    @Test
    void isolate_sameCommandOnTheOtherSide_sameOutcomeBack_andTheTraceIdTravels() {
        RemediationCommand command = new RemediationCommand("web-01", INCIDENT, "DDoS", INCIDENT + "-2");
        ActionOutcome outcome = new ActionOutcome(true, "web-01 isolated", UUID.randomUUID());
        AtomicReference<String> traceSeenByTelemetry = new AtomicReference<>();
        when(telemetryApp.isolateServer(command)).thenAnswer(call -> {
            traceSeenByTelemetry.set(MDC.get("traceId"));
            return outcome;
        });
        MDC.put("traceId", "a1b2c3d4e5f6");

        assertThat(remote.isolateServer(command)).isEqualTo(outcome);
        assertThat(traceSeenByTelemetry.get()).isEqualTo("a1b2c3d4e5f6");
    }

    @Test
    void telemetrysConflict_isRebuiltWithTheSameType() {
        ErrorType alreadyRunning = new ErrorType("chaos-already-running", "Chaos already running", 409);
        when(telemetryApp.restartServer(any())).thenThrow(new ConflictException(alreadyRunning, "busy"));

        assertThatThrownBy(() -> remote.restartServer(new RemediationCommand("web-01", INCIDENT, "x", "k")))
                .isInstanceOfSatisfying(ConflictException.class, e -> {
                    assertThat(e.type()).isEqualTo(alreadyRunning);
                    assertThat(e.detail()).isEqualTo("busy");
                });
    }

    @Test
    void telemetrysNotFound_staysA404() {
        when(telemetryApp.stopChaos("web-99")).thenThrow(new NotFoundException("server", "web-99"));

        assertThatThrownBy(() -> remote.stopChaos("web-99"))
                .isInstanceOfSatisfying(AegisException.class, e -> {
                    assertThat(e.type()).isEqualTo(ErrorType.NOT_FOUND);
                    assertThat(e.detail()).isEqualTo("server web-99 not found");
                });
    }

    @Test
    void telemetryDown_is503TelemetryUnavailable() {
        server.shutdownNow();

        assertThatThrownBy(() -> remote.listServers())
                .isInstanceOfSatisfying(AegisException.class,
                        e -> assertThat(e.type()).isEqualTo(GrpcTelemetryModule.TELEMETRY_UNAVAILABLE));
    }

    @Test
    void wrongToken_is401_notAnOutage() throws Exception {
        channel.shutdownNow();
        String name = InProcessServerBuilder.generateName();
        server.shutdownNow();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(ServerInterceptors.intercept(new InfraControlGrpcService(telemetryApp),
                        GrpcServerInterceptors.internalToken(TOKEN), GrpcServerInterceptors.traceId()))
                .build().start();
        TelemetryModule wrong = client(name, "not-the-token");

        assertThatThrownBy(wrong::listServers).isInstanceOfSatisfying(AegisException.class,
                e -> assertThat(e.type()).isEqualTo(GrpcTelemetryModule.TOKEN_REFUSED));
    }

    @Test
    void chaosCatalogue_isNotAvailableRemotely() {
        assertThatThrownBy(() -> remote.startChaos(new StartChaosCommand("DDoS on web-01", "commander")))
                .isInstanceOfSatisfying(AegisException.class,
                        e -> assertThat(e.type().httpStatus()).isEqualTo(501));
    }

    private TelemetryModule client(String name, String token) {
        channel = InProcessChannelBuilder.forName(name).directExecutor()
                .intercept(TelemetryGrpcClientAutoConfiguration.outgoingMetadata(token)).build();
        return new GrpcTelemetryModule(InfraControlServiceGrpc.newBlockingStub(channel), Duration.ofSeconds(2));
    }
}
