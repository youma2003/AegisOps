package io.aegisops.telemetry.dal.grpc;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.ChaosHandle;
import io.aegisops.proto.v1.ChaosRequest;
import io.aegisops.proto.v1.IsolationRequest;
import io.aegisops.proto.v1.ProbeServiceGrpc.ProbeServiceBlockingStub;
import io.aegisops.proto.v1.RegisterServerRequest;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.dal.ProbeUnavailableException;
import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * {@link ProbeGateway} over gRPC: translates domain records to probe.proto messages and back.
 *
 * <p>Error mapping (the probe's contract, aegis-probe/internal/api/grpc.go):
 * <ul>
 *   <li>ActionResult with success=false: a refusal, returned as {@code ProbeResult(false, ...)};</li>
 *   <li>StartChaos NOT_FOUND / ALREADY_EXISTS / INVALID_ARGUMENT / FAILED_PRECONDITION: the probe refuses, 409;</li>
 *   <li>GetSnapshot NOT_FOUND: 404;</li>
 *   <li>anything else (UNAVAILABLE, DEADLINE_EXCEEDED...): the probe cannot be reached, 503.</li>
 * </ul>
 * Every call has a deadline, so a hung probe never blocks a request thread (and its transaction) forever.
 */
public class GrpcProbeGateway implements ProbeGateway {

    private final ProbeServiceBlockingStub stub;
    private final Duration deadline;

    public GrpcProbeGateway(ProbeServiceBlockingStub stub, Duration deadline) {
        this.stub = stub;
        this.deadline = deadline;
    }

    @Override
    public ProbeResult registerServer(Server server) {
        return action("RegisterServer", () -> call().registerServer(RegisterServerRequest.newBuilder()
                .setServerId(server.serverKey())
                .setName(server.name())
                .setZone(server.zone())
                .setBaselineCpu(server.baselineCpu())
                .setBaselineMem(server.baselineMem())
                .build()));
    }

    @Override
    public ProbeResult deregisterServer(String serverKey) {
        return action("DeregisterServer", () -> call().deregisterServer(ref(serverKey)));
    }

    @Override
    public String startChaos(ChaosScenario scenario, String targetServerKey) {
        ChaosRequest request = ChaosRequest.newBuilder()
                .setScenarioId(scenario.name())
                .setServerId(targetServerKey)
                .setType(io.aegisops.proto.v1.ChaosType.valueOf(scenario.type().name()))
                .setIntensity(scenario.intensity())
                .setDurationS(scenario.durationS())
                .addAllAttackerIps(scenario.attackerIps())
                .build();
        try {
            return call().startChaos(request).getChaosId();
        } catch (StatusRuntimeException e) {
            Status.Code code = e.getStatus().getCode();
            if (code == Status.Code.NOT_FOUND || code == Status.Code.ALREADY_EXISTS
                    || code == Status.Code.INVALID_ARGUMENT || code == Status.Code.FAILED_PRECONDITION) {
                throw new ConflictException("Probe refused " + scenario.name() + " on " + targetServerKey + ": "
                        + e.getStatus().getDescription());
            }
            throw unavailable("StartChaos", e);
        }
    }

    @Override
    public ProbeResult stopChaos(String chaosId) {
        return action("StopChaos", () -> call().stopChaos(ChaosHandle.newBuilder().setChaosId(chaosId).build()));
    }

    @Override
    public ProbeResult restartServer(String serverKey) {
        return action("RestartServer", () -> call().restartServer(ref(serverKey)));
    }

    @Override
    public ProbeResult setIsolation(String serverKey, boolean isolated, String reason) {
        return action("SetIsolation", () -> call().setIsolation(IsolationRequest.newBuilder()
                .setServerId(serverKey)
                .setIsolated(isolated)
                .setReason(reason == null ? "" : reason)
                .build()));
    }

    @Override
    public MetricSample getSnapshot(String serverKey) {
        io.aegisops.proto.v1.MetricSample m;
        try {
            m = call().getSnapshot(ref(serverKey));
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw new NotFoundException("probe server", serverKey);
            }
            throw unavailable("GetSnapshot", e);
        }
        return new MetricSample(m.getServerId(), Instant.ofEpochMilli(m.getTimestampMs()), m.getCpuPercent(),
                m.getMemPercent(), m.getLatencyMs(), m.getErrorRate(), m.getRequestsPerSec(),
                ServerStatus.valueOf(m.getStatus()));
    }

    /** A fresh deadline for each call (a deadline is absolute, so it cannot be set once on the stub). */
    private ProbeServiceBlockingStub call() {
        return stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static ProbeResult action(String rpc, Supplier<ActionResult> rpcCall) {
        ActionResult r;
        try {
            r = rpcCall.get();
        } catch (StatusRuntimeException e) {
            throw unavailable(rpc, e);
        }
        String message = r.getMessage().isBlank() ? rpc + (r.getSuccess() ? " done" : " refused") : r.getMessage();
        return new ProbeResult(r.getSuccess(), message, actionId(r.getActionId()));
    }

    /** The probe sends UUIDs; anything else must not turn a successful action into an error. */
    private static UUID actionId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return UUID.randomUUID();
        }
    }

    private static ServerRef ref(String serverKey) {
        return ServerRef.newBuilder().setServerId(serverKey).build();
    }

    private static ProbeUnavailableException unavailable(String rpc, StatusRuntimeException e) {
        return new ProbeUnavailableException("Probe " + rpc + " failed: " + e.getStatus().getCode()
                + (e.getStatus().getDescription() == null ? "" : " " + e.getStatus().getDescription()), e);
    }
}
