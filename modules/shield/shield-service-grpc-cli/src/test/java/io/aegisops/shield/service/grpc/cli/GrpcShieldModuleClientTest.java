package io.aegisops.shield.service.grpc.cli;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.ws.grpc.CallContextInterceptor;
import io.aegisops.shield.ws.grpc.ShieldGrpcService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The client against the real shield-ws-grpc server (in-process), the server's facade being a mock:
 * proves both sides agree on fields, errors, trace id and token.
 */
class GrpcShieldModuleClientTest {

    private static final String TOKEN = "internal-token-for-tests";
    private static final Instant NOW = Instant.parse("2026-12-04T21:00:00Z");

    private final ShieldModule serverSide = mock(ShieldModule.class);
    private Server server;
    private ManagedChannel channel;
    private ShieldModule client;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(new ShieldGrpcService(serverSide),
                        new CallContextInterceptor(TOKEN)))
                .build().start();
        channel = InProcessChannelBuilder.forName(name).build();
        client = client(channel, TOKEN);
    }

    @AfterEach
    void stop() {
        channel.shutdownNow();
        server.shutdownNow();
        MDC.clear();
    }

    @Test
    void blockIp_roundTrip_keepsTheBlockId_andTheTraceId() {
        UUID blockId = UUID.randomUUID();
        AtomicReference<String> traceOnServer = new AtomicReference<>();
        when(serverSide.blockIp("203.0.113.7", "web-01", "DDoS", "inc-77", 60, "key-1")).thenAnswer(call -> {
            traceOnServer.set(MDC.get(TraceIds.MDC_KEY));
            return new BlockedIp(blockId, "203.0.113.7", "web-01", "DDoS", BlockSource.AI, "inc-77", NOW,
                    NOW.plusSeconds(3600));
        });
        MDC.put(TraceIds.MDC_KEY, "c0ffee123456");

        BlockedIp block = client.blockIp("203.0.113.7", "web-01", "DDoS", "inc-77", 60, "key-1");

        assertThat(block.id()).isEqualTo(blockId);
        assertThat(block.source()).isEqualTo(BlockSource.AI);
        assertThat(block.expiresAt()).isEqualTo(NOW.plusSeconds(3600));
        assertThat(traceOnServer.get()).isEqualTo("c0ffee123456");
    }

    @Test
    void nullTextIsSentAsEmpty_andComesBackAsNullOnTheServer() {
        when(serverSide.blockIp(any(), any(), any(), any(), anyInt(), any())).thenReturn(new BlockedIp(UUID.randomUUID(),
                "203.0.113.7", null, "DDoS", BlockSource.AI, "inc-77", NOW, null));

        BlockedIp block = client.blockIp("203.0.113.7", null, "DDoS", "inc-77", 0, "key-2");

        verify(serverSide).blockIp("203.0.113.7", null, "DDoS", "inc-77", 0, "key-2");
        assertThat(block.serverId()).as("no server = every server").isNull();
        assertThat(block.expiresAt()).as("ttl 0 = permanent").isNull();
    }

    @Test
    void businessError_comesBackAsTheSameAegisException() {
        when(serverSide.blockIp(any(), any(), any(), any(), anyInt(), any()))
                .thenThrow(new ConflictException("idempotencyKey key-1 was used for UNBLOCK"));

        assertThatThrownBy(() -> client.blockIp("203.0.113.7", null, "DDoS", null, 0, "key-1"))
                .isInstanceOfSatisfying(AegisException.class, e -> {
                    assertThat(e.type()).isEqualTo(ErrorType.CONFLICT);
                    assertThat(e.detail()).isEqualTo("idempotencyKey key-1 was used for UNBLOCK");
                });
    }

    @Test
    void customErrorType_survivesTheTrip() {
        ErrorType engineDown = new ErrorType("engine-unavailable", "Detection engine unavailable", 503);
        when(serverSide.getIpReputation("203.0.113.7")).thenThrow(new AegisException(engineDown, "no answer"));

        assertThatThrownBy(() -> client.getIpReputation("203.0.113.7"))
                .isInstanceOfSatisfying(AegisException.class, e -> assertThat(e.type()).isEqualTo(engineDown));
    }

    @Test
    void wrongToken_isShieldCallFailed() {
        ShieldModule intruder = client(channel, "not-the-token");

        assertThatThrownBy(() -> intruder.getIpReputation("203.0.113.7"))
                .isInstanceOfSatisfying(AegisException.class,
                        e -> assertThat(e.type()).isEqualTo(GrpcShieldModuleClient.SHIELD_CALL_FAILED));
    }

    @Test
    void shieldDown_isShieldUnavailable() {
        ManagedChannel nowhere = InProcessChannelBuilder.forName("no-such-server").build();
        try {
            assertThatThrownBy(() -> client(nowhere, TOKEN).getIpReputation("203.0.113.7"))
                    .isInstanceOfSatisfying(AegisException.class, e -> {
                        assertThat(e.type()).isEqualTo(GrpcShieldModuleClient.SHIELD_UNAVAILABLE);
                        assertThat(e.type().httpStatus()).isEqualTo(503);
                    });
        } finally {
            nowhere.shutdownNow();
        }
    }

    @Test
    void reputationAndAnomalies_roundTrip() {
        when(serverSide.getIpReputation("203.0.113.7")).thenReturn(new IpReputation("203.0.113.7", true, 3));
        when(serverSide.listActiveAnomalies("web-01")).thenReturn(List.of(new AnomalyRecord(UUID.randomUUID(),
                "an-5521", "web-01", AnomalyType.DDOS, Severity.CRITICAL, 812, 500, List.of("203.0.113.7"), NOW, null)));

        assertThat(client.getIpReputation("203.0.113.7")).isEqualTo(new IpReputation("203.0.113.7", true, 3));
        assertThat(client.listActiveAnomalies("web-01")).singleElement().satisfies(a -> {
            assertThat(a.anomalyId()).isEqualTo("an-5521");
            assertThat(a.serverKey()).isEqualTo("web-01");
            assertThat(a.type()).isEqualTo(AnomalyType.DDOS);
            assertThat(a.severity()).isEqualTo(Severity.CRITICAL);
            assertThat(a.detectedAt()).isEqualTo(NOW);
            assertThat(a.isActive()).isTrue();
        });
    }

    @Test
    void unblockIp_roundTrip() {
        client.unblockIp("203.0.113.7", "inc-77", "key-3");
        verify(serverSide).unblockIp("203.0.113.7", "inc-77", "key-3");
    }

    @Test
    void dashboardMethods_areNotOfferedRemotely() {
        assertThatThrownBy(() -> client.listRules()).isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("listRules");
        assertThatThrownBy(() -> client.login("a", "b")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> client.listUsers()).isInstanceOf(UnsupportedOperationException.class);
    }

    // ---- Spring wiring ----

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ShieldGrpcClientAutoConfiguration.class));

    @Test
    void autoConfiguration_givesARemoteShieldModule() {
        context.withPropertyValues("aegisops.shield.client.address=localhost:19192")
                .run(ctx -> assertThat(ctx).getBean(ShieldModule.class).isInstanceOf(GrpcShieldModuleClient.class));
    }

    @Test
    void autoConfiguration_stepsAsideForALocalShieldModule() {
        context.withBean(ShieldModule.class, () -> serverSide)
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(ShieldModule.class);
                    assertThat(ctx).doesNotHaveBean(ManagedChannel.class);
                });
    }

    private static ShieldModule client(ManagedChannel channel, String token) {
        return new GrpcShieldModuleClient(channel, new ShieldClientProperties("in-process", Duration.ofSeconds(2), token),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
