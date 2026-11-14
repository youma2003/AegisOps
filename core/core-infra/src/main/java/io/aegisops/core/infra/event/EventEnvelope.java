package io.aegisops.core.infra.event;

import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.UUID;

/**
 * The envelope around every Kafka event (events/schemas/envelope.schema.json).
 * Consumers skip an {@code eventId} they already processed (table processed_event).
 *
 * @param <T> the payload record, e.g. {@code ChaosLifecyclePayload}
 */
public record EventEnvelope<T>(
        UUID eventId,
        String eventType,
        int version,
        Instant occurredAt,
        String traceId,
        String source,
        T payload) {

    public EventEnvelope {
        Checks.notNull(eventId, "eventId");
        Checks.isTrue(EventTypes.ALL.contains(eventType), "unknown eventType " + eventType);
        Checks.isTrue(version >= 1, "version must be >= 1");
        Checks.notNull(occurredAt, "occurredAt");
        Checks.notBlank(traceId, "traceId");
        Checks.isTrue(Sources.ALL.contains(source), "unknown source " + source);
        Checks.notNull(payload, "payload");
    }

    /** A new version-1 event with a random id, happening now. */
    public static <T> EventEnvelope<T> of(String eventType, String source, String traceId, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, 1, Instant.now(), traceId, source, payload);
    }
}
