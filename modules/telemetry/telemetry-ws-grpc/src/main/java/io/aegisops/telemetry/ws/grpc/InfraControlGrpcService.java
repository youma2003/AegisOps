package io.aegisops.telemetry.ws.grpc;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Empty;
import io.aegisops.proto.v1.InfraControlServiceGrpc;
import io.aegisops.proto.v1.MetricSample;
import io.aegisops.proto.v1.RemediationRequest;
import io.aegisops.proto.v1.ServerInfo;
import io.aegisops.proto.v1.ServerList;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.TelemetryModule;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * InfraControlService (infra_control.proto) over the telemetry facade. Only translates proto ⇄ facade records and
 * exceptions ⇄ gRPC statuses ({@link GrpcErrors}); the rules (idempotency, history...) stay in the business layer.
 */
public class InfraControlGrpcService extends InfraControlServiceGrpc.InfraControlServiceImplBase {

    static final ErrorType INTERNAL = new ErrorType("internal", "Internal error", 500);
    private static final Logger log = LoggerFactory.getLogger(InfraControlGrpcService.class);

    private final TelemetryModule telemetry;

    public InfraControlGrpcService(TelemetryModule telemetry) {
        this.telemetry = telemetry;
    }

    @Override
    public void listServers(Empty request, StreamObserver<ServerList> out) {
        reply(out, () -> ServerList.newBuilder()
                .addAllServers(telemetry.listServers().stream().map(InfraControlGrpcService::info).toList())
                .build());
    }

    @Override
    public void getServer(ServerRef request, StreamObserver<ServerInfo> out) {
        reply(out, () -> info(telemetry.getServer(request.getServerId())));
    }

    @Override
    public void getLiveMetrics(ServerRef request, StreamObserver<MetricSample> out) {
        reply(out, () -> {
            io.aegisops.telemetry.infra.MetricSample m = telemetry.getLiveMetrics(request.getServerId());
            return MetricSample.newBuilder()
                    .setServerId(m.serverId())
                    .setTimestampMs(m.timestamp().toEpochMilli())
                    .setCpuPercent(m.cpuPercent())
                    .setMemPercent(m.memPercent())
                    .setLatencyMs(m.latencyMs())
                    .setErrorRate(m.errorRate())
                    .setRequestsPerSec(m.requestsPerSec())
                    .setStatus(m.status().name())
                    .build();
        });
    }

    @Override
    public void isolateServer(RemediationRequest request, StreamObserver<ActionResult> out) {
        remediate(request, out, telemetry::isolateServer);
    }

    @Override
    public void reintegrateServer(RemediationRequest request, StreamObserver<ActionResult> out) {
        remediate(request, out, telemetry::reintegrateServer);
    }

    @Override
    public void restartServer(RemediationRequest request, StreamObserver<ActionResult> out) {
        remediate(request, out, telemetry::restartServer);
    }

    @Override
    public void stopChaos(ServerRef request, StreamObserver<ActionResult> out) {
        reply(out, () -> result(telemetry.stopChaos(request.getServerId())));
    }

    private void remediate(RemediationRequest r, StreamObserver<ActionResult> out,
                           Function<RemediationCommand, ActionOutcome> action) {
        reply(out, () -> result(action.apply(new RemediationCommand(
                r.getServerId(), uuid(r.getIncidentId(), "incident_id"), r.getReason(), r.getIdempotencyKey()))));
    }

    /** Runs the call with the caller's trace id in the logs, and maps failures to gRPC statuses. */
    private static <T> void reply(StreamObserver<T> out, Supplier<T> call) {
        String traceId = TraceIds.reuseOrCreate(GrpcServerInterceptors.TRACE_ID.get());
        MDC.put(TraceIds.MDC_KEY, traceId);
        try {
            T response = call.get();
            out.onNext(response);
            out.onCompleted();
        } catch (AegisException e) {
            out.onError(GrpcErrors.toStatus(e));
        } catch (RuntimeException e) {
            log.error("Unexpected error in InfraControlService, traceId={}", traceId, e);
            out.onError(GrpcErrors.toStatus(new AegisException(INTERNAL, "Unexpected error, quote traceId " + traceId)));
        } finally {
            MDC.remove(TraceIds.MDC_KEY);
        }
    }

    private static ServerInfo info(ServerView v) {
        return ServerInfo.newBuilder()
                .setServerId(v.serverKey())
                .setName(v.name())
                .setZone(v.zone())
                .setStatus(v.status().name())
                .addAllNeighbours(v.neighbours())
                .build();
    }

    private static ActionResult result(ActionOutcome o) {
        return ActionResult.newBuilder()
                .setSuccess(o.success())
                .setMessage(o.message())
                .setActionId(o.actionId().toString())
                .build();
    }

    private static UUID uuid(String raw, String field) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new ValidationException(field + " must be a UUID, was '" + raw + "'");
        }
    }
}
