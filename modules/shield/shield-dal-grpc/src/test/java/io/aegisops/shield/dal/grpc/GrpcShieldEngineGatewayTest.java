package io.aegisops.shield.dal.grpc;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Blocklist;
import io.aegisops.proto.v1.RuleSet;
import io.aegisops.proto.v1.ShieldEngineServiceGrpc;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** GrpcShieldEngineGateway against a fake ShieldEngineService served in-process. */
class GrpcShieldEngineGatewayTest {

    /** What the fake engine does with the next call. */
    enum Mode { ACCEPT, REFUSE, UNAVAILABLE, HANG }

    private final AtomicReference<RuleSet> rules = new AtomicReference<>();
    private final AtomicReference<Blocklist> blocklist = new AtomicReference<>();
    private final AtomicReference<Metadata> headers = new AtomicReference<>();
    private volatile Mode mode = Mode.ACCEPT;

    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        ShieldEngineServiceGrpc.ShieldEngineServiceImplBase engine = new ShieldEngineServiceGrpc.ShieldEngineServiceImplBase() {
            @Override
            public void syncRules(RuleSet request, StreamObserver<ActionResult> response) {
                rules.set(request);
                answer(response);
            }

            @Override
            public void syncBlocklist(Blocklist request, StreamObserver<ActionResult> response) {
                blocklist.set(request);
                answer(response);
            }

            @Override
            public void getEngineStats(io.aegisops.proto.v1.Empty request,
                                       StreamObserver<io.aegisops.proto.v1.EngineStats> response) {
                if (mode == Mode.UNAVAILABLE) {
                    response.onError(io.grpc.Status.UNAVAILABLE.asRuntimeException());
                    return;
                }
                response.onNext(io.aegisops.proto.v1.EngineStats.newBuilder()
                        .setEventsPerSec(2400).setAlertsLastHour(3).setRulesVersion(17).build());
                response.onCompleted();
            }
        };
        ServerInterceptor captureHeaders = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata md,
                                                               ServerCallHandler<Q, R> next) {
                headers.set(md);
                return next.startCall(call, md);
            }
        };
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(ServerInterceptors.intercept(engine, captureHeaders)).build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }

    @AfterEach
    void stop() {
        channel.shutdownNow();
        server.shutdownNow();
        MDC.clear();
    }

    @Test
    void syncRules_sendsTheWireFormat() {
        ThresholdRule ddos = new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT, 500, 5,
                Severity.CRITICAL, AnomalyType.DDOS, true);

        gateway(null).syncRules(42, List.of(ddos));

        RuleSet sent = rules.get();
        assertThat(sent.getVersion()).isEqualTo(42);
        assertThat(sent.getRulesCount()).isEqualTo(1);
        io.aegisops.proto.v1.ThresholdRule wire = sent.getRules(0);
        assertThat(wire.getRuleId()).isEqualTo(ddos.id().toString());
        assertThat(wire.getMetric()).isEqualTo("rps_per_ip");
        assertThat(wire.getOperator()).isEqualTo("GT");
        assertThat(wire.getValue()).isEqualTo(500);
        assertThat(wire.getWindowS()).isEqualTo(5);
        assertThat(wire.getSeverity()).isEqualTo(io.aegisops.proto.v1.Severity.CRITICAL);
        assertThat(wire.getAnomalyType()).isEqualTo("DDOS");
    }

    @Test
    void stats_mapsTheEngineCounters_withTraceAndToken() {
        MDC.put(TraceIds.MDC_KEY, "a1b2c3d4e5f6");

        assertThat(gateway("s3cret-token").stats())
                .isEqualTo(new io.aegisops.shield.infra.EngineStats(2400, 3, 17));
        assertThat(headers.get().get(GrpcShieldEngineGateway.INTERNAL_TOKEN)).isEqualTo("s3cret-token");
        assertThat(headers.get().get(GrpcShieldEngineGateway.TRACE_ID)).isEqualTo("a1b2c3d4e5f6");
    }

    @Test
    void stats_engineDown_isAnError() {
        mode = Mode.UNAVAILABLE;
        assertThatThrownBy(() -> gateway(null).stats())
                .isInstanceOf(EngineCallException.class)
                .hasMessageContaining("GetEngineStats");
    }

    @Test
    void syncBlocklist_sendsEveryIp_withTraceAndToken() {
        MDC.put(TraceIds.MDC_KEY, "a1b2c3d4e5f6");

        gateway("s3cret-token").syncBlocklist(7, List.of("198.51.100.1", "2001:db8::1"));

        assertThat(blocklist.get().getVersion()).isEqualTo(7);
        assertThat(blocklist.get().getIpsList()).containsExactly("198.51.100.1", "2001:db8::1");
        assertThat(headers.get().get(GrpcShieldEngineGateway.TRACE_ID)).isEqualTo("a1b2c3d4e5f6");
        assertThat(headers.get().get(GrpcShieldEngineGateway.INTERNAL_TOKEN)).isEqualTo("s3cret-token");
    }

    @Test
    void withoutTraceOrToken_aTraceIdIsCreated_andNoTokenSent() {
        gateway(null).syncBlocklist(1, List.of());

        assertThat(headers.get().get(GrpcShieldEngineGateway.TRACE_ID)).matches("[0-9a-f]{12}");
        assertThat(headers.get().containsKey(GrpcShieldEngineGateway.INTERNAL_TOKEN)).isFalse();
    }

    @Test
    void engineSaysNo_isAnError() {
        mode = Mode.REFUSE;

        assertThatThrownBy(() -> gateway(null).syncRules(1, List.of()))
                .isInstanceOf(EngineCallException.class)
                .hasMessageContaining("rule set too old");
    }

    @Test
    void engineDown_isAnError() {
        mode = Mode.UNAVAILABLE;

        assertThatThrownBy(() -> gateway(null).syncBlocklist(1, List.of("198.51.100.1")))
                .isInstanceOf(EngineCallException.class)
                .hasMessageContaining("UNAVAILABLE");
    }

    @Test
    void engineTooSlow_hitsTheDeadline() throws Exception {
        mode = Mode.HANG;
        // A real executor here: with directExecutor a hanging handler would block the test thread itself.
        String name = InProcessServerBuilder.generateName();
        Server slow = InProcessServerBuilder.forName(name)
                .addService(new ShieldEngineServiceGrpc.ShieldEngineServiceImplBase() {
                    @Override
                    public void syncRules(RuleSet request, StreamObserver<ActionResult> response) {
                        // never answers
                    }
                }).build().start();
        ManagedChannel slowChannel = InProcessChannelBuilder.forName(name).build();
        try {
            GrpcShieldEngineGateway gateway = new GrpcShieldEngineGateway(slowChannel,
                    new ShieldEngineProperties("ignored:0", Duration.ofMillis(200), null));

            assertThatThrownBy(() -> gateway.syncRules(1, List.of()))
                    .isInstanceOf(EngineCallException.class)
                    .hasMessageContaining("DEADLINE_EXCEEDED");
        } finally {
            slowChannel.shutdownNow();
            slow.shutdownNow();
        }
    }

    private GrpcShieldEngineGateway gateway(String token) {
        return new GrpcShieldEngineGateway(channel, new ShieldEngineProperties("ignored:0", Duration.ofSeconds(2), token));
    }

    private void answer(StreamObserver<ActionResult> response) {
        switch (mode) {
            case ACCEPT -> {
                response.onNext(ActionResult.newBuilder().setSuccess(true).build());
                response.onCompleted();
            }
            case REFUSE -> {
                response.onNext(ActionResult.newBuilder().setSuccess(false).setMessage("rule set too old").build());
                response.onCompleted();
            }
            case UNAVAILABLE -> response.onError(Status.UNAVAILABLE.withDescription("engine down").asRuntimeException());
            case HANG -> {
                // no answer
            }
        }
    }
}
