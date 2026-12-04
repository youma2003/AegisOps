package io.aegisops.telemetry.ws.grpc;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Empty;
import io.aegisops.proto.v1.InfraControlServiceGrpc;
import io.aegisops.proto.v1.RemediationRequest;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.ServerStatus;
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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The real gRPC server (service + interceptors) in-process, in front of a mocked facade. */
class InfraControlGrpcServiceTest {

    private static final String TOKEN = "test-internal-token";
    private static final UUID INCIDENT = UUID.fromString("2b0d6f3e-1111-4000-8000-000000000001");

    private final TelemetryModule telemetry = mock(TelemetryModule.class);
    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(ServerInterceptors.intercept(new InfraControlGrpcService(telemetry),
                        GrpcServerInterceptors.internalToken(TOKEN), GrpcServerInterceptors.traceId()))
                .build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }

    @AfterEach
    void stop() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void withoutTheInternalToken_isUnauthenticated_andTheFacadeIsNotCalled() {
        InfraControlServiceGrpc.InfraControlServiceBlockingStub anonymous = InfraControlServiceGrpc.newBlockingStub(channel);

        assertThatThrownBy(() -> anonymous.listServers(Empty.getDefaultInstance()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
        verifyNoInteractions(telemetry);
    }

    @Test
    void listServers_mapsTheViews() {
        when(telemetry.listServers()).thenReturn(List.of(
                new ServerView("web-01", "Web 01", "eu-west-1a", ServerStatus.ISOLATED, List.of("db-01", "lb-01"))));

        var info = stub().listServers(Empty.getDefaultInstance()).getServers(0);

        assertThat(info.getServerId()).isEqualTo("web-01");
        assertThat(info.getStatus()).isEqualTo("ISOLATED");
        assertThat(info.getNeighboursList()).containsExactly("db-01", "lb-01");
    }

    @Test
    void isolate_buildsTheCommand_andReturnsTheOutcome() {
        UUID actionId = UUID.randomUUID();
        RemediationCommand expected = new RemediationCommand("web-01", INCIDENT, "DDoS", INCIDENT + "-1");
        when(telemetry.isolateServer(expected)).thenReturn(new ActionOutcome(true, "web-01 isolated", actionId));

        ActionResult result = stub().isolateServer(RemediationRequest.newBuilder().setServerId("web-01")
                .setIncidentId(INCIDENT.toString()).setReason("DDoS").setIdempotencyKey(INCIDENT + "-1").build());

        assertThat(result.getSuccess()).isTrue();
        assertThat(result.getActionId()).isEqualTo(actionId.toString());
        verify(telemetry).isolateServer(expected);
    }

    @Test
    void aConflict_isFailedPrecondition_withTheProblemTypeInTheTrailers() {
        when(telemetry.isolateServer(any())).thenThrow(new ConflictException(
                new ErrorType("conflict", "Conflict", 409), "Idempotency key k was already used for RESTART"));

        assertThatThrownBy(() -> stub().isolateServer(request("k")))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
                    assertThat(e.getStatus().getDescription()).contains("already used for RESTART");
                    assertThat(e.getTrailers().get(GrpcErrors.TYPE)).isEqualTo("conflict");
                    assertThat(e.getTrailers().get(GrpcErrors.STATUS)).isEqualTo("409");
                });
    }

    @Test
    void aBadIncidentId_isInvalidArgument() {
        RemediationRequest bad = request("k").toBuilder().setIncidentId("not-a-uuid").build();

        assertThatThrownBy(() -> stub().isolateServer(bad))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        verifyNoInteractions(telemetry);
    }

    @Test
    void anUnexpectedError_isInternal_withoutLeakingItsMessage() {
        when(telemetry.stopChaos("web-01")).thenThrow(new IllegalStateException("password=hunter2"));

        assertThatThrownBy(() -> stub().stopChaos(ServerRef.newBuilder().setServerId("web-01").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
                    assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
                    assertThat(e.getStatus().getDescription()).doesNotContain("hunter2");
                });
    }

    private InfraControlServiceGrpc.InfraControlServiceBlockingStub stub() {
        Metadata headers = new Metadata();
        headers.put(GrpcServerInterceptors.TOKEN, TOKEN);
        return InfraControlServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }

    private static RemediationRequest request(String key) {
        return RemediationRequest.newBuilder().setServerId("web-01").setIncidentId(INCIDENT.toString())
                .setReason("DDoS").setIdempotencyKey(key).build();
    }
}
