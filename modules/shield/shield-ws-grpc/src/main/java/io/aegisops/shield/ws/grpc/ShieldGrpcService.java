package io.aegisops.shield.ws.grpc;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Anomaly;
import io.aegisops.proto.v1.AnomalyList;
import io.aegisops.proto.v1.BlockIpRequest;
import io.aegisops.proto.v1.IpRef;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.proto.v1.Severity;
import io.aegisops.proto.v1.ShieldServiceGrpc;
import io.aegisops.proto.v1.UnblockIpRequest;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.service.api.ShieldModule;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * ShieldService (proto/aegisops/v1/shield.proto): the AI agent's tools, each one a facade call.
 * <ul>
 *   <li>proto3 has no null: an empty {@code server_id} means every server, an empty {@code incident_id} none;</li>
 *   <li>BlockIp and UnblockIp are idempotent on {@code idempotency_key} (required): a retry returns the first
 *       result, nothing is done twice;</li>
 *   <li>business errors become gRPC statuses (see {@link GrpcErrors}); {@code ActionResult.success} is then
 *       not sent, so a returned ActionResult always means success.</li>
 * </ul>
 * The audit actor of every change is AI_COMMANDER (set by the service layer).
 */
public class ShieldGrpcService extends ShieldServiceGrpc.ShieldServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(ShieldGrpcService.class);

    private final ShieldModule shield;

    public ShieldGrpcService(ShieldModule shield) {
        this.shield = shield;
    }

    @Override
    public void blockIp(BlockIpRequest request, StreamObserver<ActionResult> response) {
        answer(response, () -> {
            BlockedIp block = shield.blockIp(request.getIp(), orNull(request.getServerId()), request.getReason(),
                    orNull(request.getIncidentId()), request.getTtlMinutes(), orNull(request.getIdempotencyKey()));
            String where = block.serverId() == null ? "every server" : block.serverId();
            String until = block.expiresAt() == null ? "permanently" : "until " + block.expiresAt();
            return ActionResult.newBuilder().setSuccess(true).setActionId(block.id().toString())
                    .setMessage("Blocked " + block.ip() + " on " + where + " " + until).build();
        });
    }

    @Override
    public void unblockIp(UnblockIpRequest request, StreamObserver<ActionResult> response) {
        answer(response, () -> {
            shield.unblockIp(request.getIp(), orNull(request.getIncidentId()), orNull(request.getIdempotencyKey()));
            return ActionResult.newBuilder().setSuccess(true).setMessage("Unblocked " + request.getIp()).build();
        });
    }

    @Override
    public void getIpReputation(IpRef request, StreamObserver<io.aegisops.proto.v1.IpReputation> response) {
        answer(response, () -> {
            IpReputation reputation = shield.getIpReputation(request.getIp());
            return io.aegisops.proto.v1.IpReputation.newBuilder()
                    .setIp(reputation.ip())
                    .setBlocked(reputation.blocked())
                    .setAnomaliesLast24H(reputation.anomaliesLast24h())
                    .build();
        });
    }

    @Override
    public void listActiveAnomalies(ServerRef request, StreamObserver<AnomalyList> response) {
        answer(response, () -> AnomalyList.newBuilder()
                .addAllAnomalies(shield.listActiveAnomalies(request.getServerId()).stream()
                        .map(ShieldGrpcService::toProto).toList())
                .build());
    }

    static Anomaly toProto(AnomalyRecord a) {
        return Anomaly.newBuilder()
                .setAnomalyId(a.anomalyId())
                .setServerId(a.serverKey())
                .setType(a.type().name())
                .setSeverity(Severity.valueOf(a.severity().name()))
                .setDetectedAtMs(a.detectedAt().toEpochMilli())
                .build();
    }

    /** One answer or one error per call; business errors keep their type, anything else is INTERNAL. */
    private static <T> void answer(StreamObserver<T> response, Supplier<T> call) {
        T result;
        try {
            result = call.get();
        } catch (AegisException e) {
            response.onError(GrpcErrors.toStatus(e));
            return;
        } catch (RuntimeException e) {
            log.error("Unexpected error in a ShieldService call", e);
            response.onError(GrpcErrors.internal());
            return;
        }
        response.onNext(result);
        response.onCompleted();
    }

    private static String orNull(String protoText) {
        return protoText == null || protoText.isBlank() ? null : protoText;
    }
}
