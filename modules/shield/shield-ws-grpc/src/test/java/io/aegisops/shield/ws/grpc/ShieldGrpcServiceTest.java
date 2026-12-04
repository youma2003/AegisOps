package io.aegisops.shield.ws.grpc;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.AnomalyList;
import io.aegisops.proto.v1.BlockIpRequest;
import io.aegisops.proto.v1.IpRef;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.proto.v1.ShieldServiceGrpc;
import io.aegisops.proto.v1.ShieldServiceGrpc.ShieldServiceBlockingStub;
import io.aegisops.proto.v1.UnblockIpRequest;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.service.api.ShieldModule;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

/** ShieldService served in-process (real interceptor, real mapping) in front of a mocked facade. */
class ShieldGrpcServiceTest {

    private static final String TOKEN = "internal-token-for-tests";
    private static final Instant NOW = Instant.parse("2026-12-04T21:00:00Z");

    private final ShieldModule shield = mock(ShieldModule.class);
    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(new ShieldGrpcService(shield),
                        new CallContextInterceptor(TOKEN)))
                .build().start();
        channel = InProcessChannelBuilder.forName(name).build();
    }

    @AfterEach
    void stop() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void blockIp_callsTheFacade_emptyTextBecomesNull_traceIdIsInTheMdc() {
        UUID blockId = UUID.randomUUID();
        AtomicReference<String> traceSeenByFacade = new AtomicReference<>();
        when(shield.blockIp("203.0.113.7", null, "DDoS", "inc-77", 60, "key-1")).thenAnswer(call -> {
            traceSeenByFacade.set(MDC.get(TraceIds.MDC_KEY));
            return new BlockedIp(blockId, "203.0.113.7", null, "DDoS", BlockSource.AI, "inc-77", NOW,
                    NOW.plusSeconds(3600));
        });
        AtomicReference<Metadata> responseHeaders = new AtomicReference<>();

        ActionResult result = stub(TOKEN, "a1b2c3d4e5f6")
                .withInterceptors(MetadataUtils.newCaptureMetadataInterceptor(responseHeaders, new AtomicReference<>()))
                .blockIp(BlockIpRequest.newBuilder().setIp("203.0.113.7").setReason("DDoS")
                        .setIncidentId("inc-77").setTtlMinutes(60).setIdempotencyKey("key-1").build());

        assertThat(result.getSuccess()).isTrue();
        assertThat(result.getActionId()).isEqualTo(blockId.toString());
        assertThat(result.getMessage()).contains("203.0.113.7", "every server");
        assertThat(traceSeenByFacade.get()).isEqualTo("a1b2c3d4e5f6");
        assertThat(responseHeaders.get().get(CallContextInterceptor.TRACE_ID)).isEqualTo("a1b2c3d4e5f6");
    }

    @Test
    void missingOrWrongToken_isUnauthenticated_andNothingIsCalled() {
        BlockIpRequest request = BlockIpRequest.newBuilder().setIp("203.0.113.7").setReason("x")
                .setIdempotencyKey("k").build();

        for (String token : new String[]{null, "wrong-token"}) {
            assertThatThrownBy(() -> stub(token, null).blockIp(request))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
        }
        verify(shield, never()).blockIp(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void validationError_isInvalidArgument_withTheErrorTypeInTrailers() {
        when(shield.blockIp(any(), any(), any(), any(), anyInt(), any()))
                .thenThrow(new ValidationException("not a valid IP address: nope"));

        assertThatThrownBy(() -> stub(TOKEN, null).blockIp(BlockIpRequest.newBuilder().setIp("nope")
                .setReason("x").setIdempotencyKey("k").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
                    assertThat(e.getStatus().getDescription()).isEqualTo("not a valid IP address: nope");
                    assertThat(e.getTrailers().get(GrpcErrors.TYPE)).isEqualTo("validation");
                    assertThat(e.getTrailers().get(GrpcErrors.STATUS)).isEqualTo("400");
                });
    }

    @Test
    void conflictIsFailedPrecondition_notFoundIsNotFound() {
        when(shield.blockIp(any(), any(), any(), any(), anyInt(), any()))
                .thenThrow(new ConflictException("idempotencyKey k was used for UNBLOCK"));
        doThrow(new NotFoundException("blocked IP", "198.51.100.1")).when(shield).unblockIp("198.51.100.1", null, "k2");

        assertThatThrownBy(() -> stub(TOKEN, null).blockIp(BlockIpRequest.newBuilder().setIp("203.0.113.7")
                .setReason("x").setIdempotencyKey("k").build()))
                .satisfies(e -> assertThat(Status.fromThrowable(e).getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));
        assertThatThrownBy(() -> stub(TOKEN, null).unblockIp(UnblockIpRequest.newBuilder()
                .setIp("198.51.100.1").setIdempotencyKey("k2").build()))
                .satisfies(e -> assertThat(Status.fromThrowable(e).getCode()).isEqualTo(Status.Code.NOT_FOUND));
    }

    @Test
    void unexpectedError_isInternal_withoutDetails() {
        when(shield.getIpReputation(any())).thenThrow(new IllegalStateException("db password hunter2"));

        assertThatThrownBy(() -> stub(TOKEN, null).getIpReputation(IpRef.newBuilder().setIp("203.0.113.7").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
                    assertThat(e.getStatus().getDescription()).doesNotContain("hunter2");
                });
    }

    @Test
    void unblockIp_passesTheKey() {
        ActionResult result = stub(TOKEN, null).unblockIp(UnblockIpRequest.newBuilder().setIp("203.0.113.7")
                .setIncidentId("inc-77").setIdempotencyKey("key-2").build());

        assertThat(result.getSuccess()).isTrue();
        verify(shield).unblockIp("203.0.113.7", "inc-77", "key-2");
    }

    @Test
    void reputationAndAnomalies_areMapped() {
        when(shield.getIpReputation("203.0.113.7")).thenReturn(new IpReputation("203.0.113.7", true, 4));
        when(shield.listActiveAnomalies("web-01")).thenReturn(List.of(new AnomalyRecord(UUID.randomUUID(),
                "an-5521", "web-01", AnomalyType.DDOS, Severity.CRITICAL, 812, 500, List.of("203.0.113.7"), NOW, null)));

        io.aegisops.proto.v1.IpReputation reputation =
                stub(TOKEN, null).getIpReputation(IpRef.newBuilder().setIp("203.0.113.7").build());
        AnomalyList anomalies = stub(TOKEN, null).listActiveAnomalies(ServerRef.newBuilder().setServerId("web-01").build());

        assertThat(reputation.getBlocked()).isTrue();
        assertThat(reputation.getAnomaliesLast24H()).isEqualTo(4);
        assertThat(anomalies.getAnomaliesList()).singleElement().satisfies(a -> {
            assertThat(a.getAnomalyId()).isEqualTo("an-5521");
            assertThat(a.getType()).isEqualTo("DDOS");
            assertThat(a.getSeverity()).isEqualTo(io.aegisops.proto.v1.Severity.CRITICAL);
            assertThat(a.getDetectedAtMs()).isEqualTo(NOW.toEpochMilli());
        });
    }

    @Test
    void theRealServerStartsOnAFreePortAndStops() {
        ShieldGrpcServer real = new ShieldGrpcServer(new ShieldGrpcProperties(true, 0, TOKEN),
                new ShieldGrpcService(shield));
        real.start();
        try {
            assertThat(real.isRunning()).isTrue();
            assertThat(real.port()).isPositive();
        } finally {
            real.stop();
        }
        assertThat(real.isRunning()).isFalse();
    }

    private ShieldServiceBlockingStub stub(String token, String traceId) {
        Metadata md = new Metadata();
        if (token != null) {
            md.put(CallContextInterceptor.INTERNAL_TOKEN, token);
        }
        if (traceId != null) {
            md.put(CallContextInterceptor.TRACE_ID, traceId);
        }
        return ShieldServiceGrpc.newBlockingStub(channel).withInterceptors(MetadataUtils.newAttachHeadersInterceptor(md));
    }
}
