package io.aegisops.telemetry.api;

import io.aegisops.telemetry.infra.MetricSample;

import java.util.List;

/**
 * Facade of the telemetry module (owner: M1): the ONLY way into it.
 *
 * <p>Called by telemetry-ws-grpc (InfraControlService, for commander), telemetry-ws-rest (dashboard)
 * and, if needed, by other modules. Implemented by TelemetryModuleImpl in telemetry-service-impl.
 *
 * <p>Rules for every method:
 * <ul>
 *   <li>{@code serverKey} is the readable key ({@code web-01}), never the database UUID.</li>
 *   <li>Unknown server: {@link io.aegisops.core.infra.error.NotFoundException}.
 *       Invalid input: {@link io.aegisops.core.infra.error.ValidationException}.</li>
 * </ul>
 *
 * <p>Shared contract: only add methods, never rename or remove them.
 */
public interface TelemetryModule {

    /** All servers of the fleet. Empty list when there are none. (ListServers) */
    List<ServerView> listServers();

    /** One server with its neighbours. (GetServer) */
    ServerView getServer(String serverKey);

    /** Live metrics right now, read from the Go probe; not stored. (GetLiveMetrics) */
    MetricSample getLiveMetrics(String serverKey);

    /**
     * Isolates the server: status becomes ISOLATED, it stops receiving traffic, a history row is written.
     * Idempotent on {@link RemediationCommand#idempotencyKey()}: a repeated key returns the first outcome.
     * (IsolateServer)
     */
    ActionOutcome isolateServer(RemediationCommand command);

    /** Brings an isolated server back: status becomes UP. Idempotent like {@link #isolateServer}. (ReintegrateServer) */
    ActionOutcome reintegrateServer(RemediationCommand command);

    /** Restarts the server (DOWN then UP). Idempotent like {@link #isolateServer}. (RestartServer) */
    ActionOutcome restartServer(RemediationCommand command);

    /**
     * Stops the chaos running on this server and publishes ChaosStoppedEvent.
     * Naturally idempotent: no chaos running = success, nothing to do. (StopChaos)
     */
    ActionOutcome stopChaos(String serverKey);

    // ---- Chaos catalogue, used by the dashboard (telemetry-ws-rest); not in infra_control.proto ----

    /** Every scenario of the chaos catalogue, e.g. "DDoS on web-01". Empty list when there are none. */
    List<ChaosScenarioView> listChaosScenarios();

    /**
     * Starts a scenario of the catalogue on the Go probe and publishes ChaosInjectedEvent.
     * Unknown scenario: {@link io.aegisops.core.infra.error.NotFoundException}.
     * The scenario (or its target server) already has a RUNNING chaos:
     * {@link io.aegisops.core.infra.error.ConflictException} of type {@code chaos-already-running}.
     *
     * @return the new RUNNING run
     */
    ChaosRunView startChaos(StartChaosCommand command);
}
