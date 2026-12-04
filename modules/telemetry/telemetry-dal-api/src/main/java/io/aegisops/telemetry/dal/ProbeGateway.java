package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;

/**
 * The Go aegis-probe, seen from telemetry: mirrors {@code ProbeService} in probe.proto.
 * Implemented by telemetry-dal-grpc; used by the business services (ServerService, ChaosService).
 *
 * <p>Works with domain records only: the generated gRPC classes never leave the implementation.
 * Servers are named by their key ({@code web-01}), which is the {@code server_id} of the proto.
 *
 * <p>Errors: a refusal by the probe is a {@link ProbeResult} with {@code success=false}; a probe that cannot be
 * reached throws {@link ProbeUnavailableException}.
 */
public interface ProbeGateway {

    /** Adds the server to the simulated fleet (RegisterServer). */
    ProbeResult registerServer(Server server);

    /** Removes the server from the simulated fleet (DeregisterServer). */
    ProbeResult deregisterServer(String serverKey);

    /**
     * Starts the scenario on its target server (StartChaos). The scenario only holds the target's UUID, so the
     * caller gives its key.
     *
     * <p>StartChaos answers a handle, not an ActionResult, so a refusal cannot be a {@code success=false}: the probe
     * refusing (unknown server, chaos already running there) throws
     * {@link io.aegisops.core.infra.error.ConflictException}; an unreachable probe throws
     * {@link ProbeUnavailableException}.
     *
     * @return the probe's handle for this chaos, e.g. {@code c-91}
     */
    String startChaos(ChaosScenario scenario, String targetServerKey);

    /** Stops a running chaos by its handle (StopChaos). */
    ProbeResult stopChaos(String chaosId);

    /** Restarts the server: DOWN then UP (RestartServer). */
    ProbeResult restartServer(String serverKey);

    /** Isolates the server (it stops receiving traffic) or brings it back (SetIsolation). */
    ProbeResult setIsolation(String serverKey, boolean isolated, String reason);

    /** Live metrics of the server right now; not stored (GetSnapshot). */
    MetricSample getSnapshot(String serverKey);
}
