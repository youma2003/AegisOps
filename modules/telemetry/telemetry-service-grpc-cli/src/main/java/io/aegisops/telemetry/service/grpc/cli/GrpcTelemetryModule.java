package io.aegisops.telemetry.service.grpc.cli;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Empty;
import io.aegisops.proto.v1.InfraControlServiceGrpc.InfraControlServiceBlockingStub;
import io.aegisops.proto.v1.RemediationRequest;
import io.aegisops.proto.v1.ServerInfo;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ServerStatus;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * {@link TelemetryModule} implemented by calling telemetry-app's InfraControlService: for the caller it behaves like
 * the local facade, including the exceptions. An error from telemetry comes back as the same AegisException (type
 * from the x-error-* trailers); telemetry unreachable or too slow is 503 {@link #TELEMETRY_UNAVAILABLE}.
 *
 * <p>The chaos catalogue (listChaosScenarios, startChaos) is a dashboard feature, not in infra_control.proto: 501.
 */
public class GrpcTelemetryModule implements TelemetryModule {

    public static final ErrorType TELEMETRY_UNAVAILABLE =
            new ErrorType("telemetry-unavailable", "Telemetry unavailable", 503);
    public static final ErrorType TOKEN_REFUSED =
            new ErrorType("internal-token-refused", "Internal token refused", 401);
    public static final ErrorType NOT_REMOTE =
            new ErrorType("not-available-remotely", "Not available over gRPC", 501);

    static final Metadata.Key<String> ERROR_TYPE = Metadata.Key.of("x-error-type", Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> ERROR_TITLE = Metadata.Key.of("x-error-title", Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> ERROR_STATUS = Metadata.Key.of("x-error-status", Metadata.ASCII_STRING_MARSHALLER);

    private final InfraControlServiceBlockingStub stub;
    private final Duration deadline;

    public GrpcTelemetryModule(InfraControlServiceBlockingStub stub, Duration deadline) {
        this.stub = stub;
        this.deadline = deadline;
    }

    @Override
    public List<ServerView> listServers() {
        return call("ListServers", () -> call().listServers(Empty.getDefaultInstance()).getServersList().stream()
                .map(GrpcTelemetryModule::view).toList());
    }

    @Override
    public ServerView getServer(String serverKey) {
        return call("GetServer", () -> view(call().getServer(ref(serverKey))));
    }

    @Override
    public MetricSample getLiveMetrics(String serverKey) {
        return call("GetLiveMetrics", () -> {
            io.aegisops.proto.v1.MetricSample m = call().getLiveMetrics(ref(serverKey));
            return new MetricSample(m.getServerId(), Instant.ofEpochMilli(m.getTimestampMs()), m.getCpuPercent(),
                    m.getMemPercent(), m.getLatencyMs(), m.getErrorRate(), m.getRequestsPerSec(),
                    ServerStatus.valueOf(m.getStatus()));
        });
    }

    @Override
    public ActionOutcome isolateServer(RemediationCommand command) {
        return call("IsolateServer", () -> outcome(call().isolateServer(request(command))));
    }

    @Override
    public ActionOutcome reintegrateServer(RemediationCommand command) {
        return call("ReintegrateServer", () -> outcome(call().reintegrateServer(request(command))));
    }

    @Override
    public ActionOutcome restartServer(RemediationCommand command) {
        return call("RestartServer", () -> outcome(call().restartServer(request(command))));
    }

    @Override
    public ActionOutcome stopChaos(String serverKey) {
        return call("StopChaos", () -> outcome(call().stopChaos(ref(serverKey))));
    }

    @Override
    public List<ChaosScenarioView> listChaosScenarios() {
        throw new AegisException(NOT_REMOTE, "listChaosScenarios is only on telemetry's REST API");
    }

    @Override
    public ChaosRunView startChaos(StartChaosCommand command) {
        throw new AegisException(NOT_REMOTE, "startChaos is only on telemetry's REST API");
    }

    /** A fresh deadline for each call (a deadline is a moment, not a duration). */
    private InfraControlServiceBlockingStub call() {
        return stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static <T> T call(String rpc, Supplier<T> rpcCall) {
        try {
            return rpcCall.get();
        } catch (StatusRuntimeException e) {
            throw translate(rpc, e);
        }
    }

    /** Rebuilds telemetry's own exception when the trailers carry its type, else "telemetry unavailable". */
    static AegisException translate(String rpc, StatusRuntimeException e) {
        Metadata trailers = e.getTrailers();
        String slug = trailers == null ? null : trailers.get(ERROR_TYPE);
        String detail = e.getStatus().getDescription() == null ? rpc + " failed" : e.getStatus().getDescription();
        if (slug != null) {
            int status = Integer.parseInt(trailers.get(ERROR_STATUS));
            ErrorType type = new ErrorType(slug, trailers.get(ERROR_TITLE), status);
            return status == 409 ? new ConflictException(type, detail) : new AegisException(type, detail);
        }
        if (e.getStatus().getCode() == io.grpc.Status.Code.UNAUTHENTICATED) {
            return new AegisException(TOKEN_REFUSED, "Telemetry refused " + rpc + ": " + detail
                    + " (check aegis.grpc.internal-token on both apps)", e);
        }
        return new AegisException(TELEMETRY_UNAVAILABLE,
                "Telemetry " + rpc + " failed: " + e.getStatus().getCode() + " " + detail, e);
    }

    private static ServerRef ref(String serverKey) {
        return ServerRef.newBuilder().setServerId(serverKey).build();
    }

    private static RemediationRequest request(RemediationCommand c) {
        return RemediationRequest.newBuilder()
                .setServerId(c.serverKey())
                .setIncidentId(c.incidentId().toString())
                .setReason(c.reason())
                .setIdempotencyKey(c.idempotencyKey())
                .build();
    }

    private static ServerView view(ServerInfo s) {
        return new ServerView(s.getServerId(), s.getName(), s.getZone(), ServerStatus.valueOf(s.getStatus()),
                List.copyOf(s.getNeighboursList()));
    }

    private static ActionOutcome outcome(ActionResult r) {
        return new ActionOutcome(r.getSuccess(), r.getMessage(), UUID.fromString(r.getActionId()));
    }
}
