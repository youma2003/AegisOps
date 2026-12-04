package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.event.ChaosLifecyclePayload;

/**
 * The Kafka events telemetry produces, on topic {@code aegis.chaos.lifecycle}
 * (events/schemas/chaos-lifecycle.schema.json; consumers: commander, shield).
 * Implemented by telemetry-dal-messaging; used by ChaosService.
 *
 * <p>Takes only the payload: the implementation wraps it in the shared envelope (eventId, eventType, version,
 * occurredAt, traceId, source = telemetry-app) and uses the server key as the record key.
 */
public interface TelemetryEventPublisher {

    /** Publishes ChaosInjectedEvent: a chaos has started on the probe. */
    void chaosInjected(ChaosLifecyclePayload payload);

    /** Publishes ChaosStoppedEvent: a chaos has ended (stopped, finished or failed). */
    void chaosStopped(ChaosLifecyclePayload payload);
}
