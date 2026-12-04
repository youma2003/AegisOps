package io.aegisops.telemetry.dal.grpc;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.ChaosHandle;
import io.aegisops.proto.v1.ChaosRequest;
import io.aegisops.proto.v1.IsolationRequest;
import io.aegisops.proto.v1.ProbeServiceGrpc;
import io.aegisops.proto.v1.RegisterServerRequest;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.telemetry.dal.ProbeUnavailableException;
import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.ChaosType;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real gRPC client code against a fake probe served in-process (same contract as aegis-probe/internal/api). */
class GrpcProbeGatewayTest {

    private static final String ACTION_ID = "d0943d4c-5776-47b4-a924-83095f705439";

    private final FakeProbe probe = new FakeProbe();
    private io.grpc.Server server;
    private ManagedChannel channel;
    private GrpcProbeGateway gateway;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor().addService(probe).build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        gateway = new GrpcProbeGateway(ProbeServiceGrpc.newBlockingStub(channel), Duration.ofMillis(500));
    }

    @AfterEach
    void stop() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void registerServer_sendsTheKeyAsServerId() {
        Server web = new Server(UUID.randomUUID(), "web-01", "Web 01", "eu-west-1a", ServerStatus.UP, 20, 35);

        ProbeResult result = gateway.registerServer(web);

        assertThat(result).isEqualTo(new ProbeResult(true, "web-01 registered", UUID.fromString(ACTION_ID)));
        RegisterServerRequest sent = (RegisterServerRequest) probe.lastRequest.get();
        assertThat(sent.getServerId()).isEqualTo("web-01");
        assertThat(sent.getZone()).isEqualTo("eu-west-1a");
        assertThat(sent.getBaselineMem()).isEqualTo(35);
    }

    @Test
    void startChaos_mapsTheScenario_andReturnsTheHandle() {
        assertThat(gateway.startChaos(ddos(), "web-01")).isEqualTo("c-1");

        ChaosRequest sent = (ChaosRequest) probe.lastRequest.get();
        assertThat(sent.getScenarioId()).isEqualTo("DDoS on web-01");
        assertThat(sent.getServerId()).isEqualTo("web-01");
        assertThat(sent.getType()).isEqualTo(io.aegisops.proto.v1.ChaosType.DDOS_FLOOD);
        assertThat(sent.getIntensity()).isEqualTo(0.8);
        assertThat(sent.getDurationS()).isEqualTo(60);
        assertThat(sent.getAttackerIpsList()).containsExactly("203.0.113.7", "198.51.100.23");
    }

    @Test
    void startChaos_probeRefuses_isAConflict() {
        probe.startError = Status.ALREADY_EXISTS.withDescription("chaos already running on this server: web-01 (c-1)");

        assertThatThrownBy(() -> gateway.startChaos(ddos(), "web-01"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("chaos already running");
    }

    @Test
    void stopChaos_refusal_isAResultNotAnError() {
        probe.success = false;

        ProbeResult result = gateway.stopChaos("c-9");

        assertThat(result.success()).isFalse();
        assertThat(((ChaosHandle) probe.lastRequest.get()).getChaosId()).isEqualTo("c-9");
    }

    @Test
    void setIsolation_sendsFlagAndReason() {
        gateway.setIsolation("web-01", true, "DDoS detected");

        IsolationRequest sent = (IsolationRequest) probe.lastRequest.get();
        assertThat(sent.getIsolated()).isTrue();
        assertThat(sent.getReason()).isEqualTo("DDoS detected");
    }

    @Test
    void getSnapshot_mapsTheSample_andUnknownServerIs404() {
        MetricSample m = gateway.getSnapshot("web-01");

        assertThat(m.serverId()).isEqualTo("web-01");
        assertThat(m.timestamp()).isEqualTo(Instant.ofEpochMilli(1_700_000_000_000L));
        assertThat(m.requestsPerSec()).isEqualTo(1840);
        assertThat(m.status()).isEqualTo(ServerStatus.DEGRADED);

        assertThatThrownBy(() -> gateway.getSnapshot("web-99")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void probeDown_is503() {
        server.shutdownNow();

        assertThatThrownBy(() -> gateway.restartServer("web-01")).isInstanceOf(ProbeUnavailableException.class);
        assertThatThrownBy(() -> gateway.startChaos(ddos(), "web-01")).isInstanceOf(ProbeUnavailableException.class);
    }

    @Test
    void slowProbe_hitsTheDeadline_is503() {
        GrpcProbeGateway impatient = new GrpcProbeGateway(ProbeServiceGrpc.newBlockingStub(channel), Duration.ofMillis(1));
        probe.delayMs = 200;

        assertThatThrownBy(() -> impatient.restartServer("web-01"))
                .isInstanceOf(ProbeUnavailableException.class)
                .hasMessageContaining("DEADLINE_EXCEEDED");
    }

    private static ChaosScenario ddos() {
        return new ChaosScenario(UUID.randomUUID(), "DDoS on web-01", ChaosType.DDOS_FLOOD, 0.8, 60,
                UUID.randomUUID(), List.of("203.0.113.7", "198.51.100.23"));
    }

    /** Answers like aegis-probe: refusals as success=false, StartChaos errors as gRPC statuses. */
    static class FakeProbe extends ProbeServiceGrpc.ProbeServiceImplBase {
        final AtomicReference<Object> lastRequest = new AtomicReference<>();
        volatile boolean success = true;
        volatile Status startError;
        volatile long delayMs;

        @Override
        public void registerServer(RegisterServerRequest r, StreamObserver<ActionResult> out) {
            reply(r, r.getServerId() + " registered", out);
        }

        @Override
        public void startChaos(ChaosRequest r, StreamObserver<ChaosHandle> out) {
            lastRequest.set(r);
            if (startError != null) {
                out.onError(startError.asRuntimeException());
                return;
            }
            out.onNext(ChaosHandle.newBuilder().setChaosId("c-1").build());
            out.onCompleted();
        }

        @Override
        public void stopChaos(ChaosHandle h, StreamObserver<ActionResult> out) {
            reply(h, success ? h.getChaosId() + " stopped" : "unknown chaos: " + h.getChaosId(), out);
        }

        @Override
        public void restartServer(ServerRef r, StreamObserver<ActionResult> out) {
            reply(r, r.getServerId() + " restarted", out);
        }

        @Override
        public void setIsolation(IsolationRequest r, StreamObserver<ActionResult> out) {
            reply(r, r.getServerId() + " isolated", out);
        }

        @Override
        public void getSnapshot(ServerRef r, StreamObserver<io.aegisops.proto.v1.MetricSample> out) {
            if (!r.getServerId().equals("web-01")) {
                out.onError(Status.NOT_FOUND.withDescription("unknown server " + r.getServerId()).asRuntimeException());
                return;
            }
            out.onNext(io.aegisops.proto.v1.MetricSample.newBuilder().setServerId("web-01")
                    .setTimestampMs(1_700_000_000_000L).setCpuPercent(73).setMemPercent(40).setLatencyMs(1242)
                    .setErrorRate(0.25).setRequestsPerSec(1840).setStatus("DEGRADED").build());
            out.onCompleted();
        }

        private void reply(Object request, String message, StreamObserver<ActionResult> out) {
            lastRequest.set(request);
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            out.onNext(ActionResult.newBuilder().setSuccess(success).setMessage(message).setActionId(ACTION_ID).build());
            out.onCompleted();
        }
    }
}
