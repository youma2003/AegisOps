package io.aegisops.commander.dal;

import io.aegisops.commander.infra.event.RemediationCompletedPayload;

/**
 * Publishes AutoRemediationCompletedEvent on Kafka topic aegis.remediation.completed
 * (events/schemas/remediation-completed.schema.json) when an incident ends: shield closes the anomaly of a RESOLVED one.
 * Implemented by commander-dal-messaging, which wraps the payload in an EventEnvelope.
 */
public interface RemediationEventPublisher {

    /** AutoRemediationCompletedEvent; a failure is reported as a RuntimeException (the incident is already stored). */
    void remediationCompleted(RemediationCompletedPayload payload);
}
