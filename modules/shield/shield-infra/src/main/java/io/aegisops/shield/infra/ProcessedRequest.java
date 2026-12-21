package io.aegisops.shield.infra;

import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.UUID;

/**
 * An AI request, or a Kafka event (key {@code event:<eventId>}), already handled (table processed_request), so the
 * same idempotencyKey sent again does nothing twice.
 *
 * @param operation e.g. {@code BLOCK_IP}; a key reused for another operation is refused
 * @param resultId  what the first call produced (the BlockedIp id for BLOCK_IP), or {@code null} when it returns nothing
 */
public record ProcessedRequest(UUID id, String idempotencyKey, String operation, UUID resultId, Instant processedAt) {

    public ProcessedRequest {
        Checks.notNull(id, "id");
        Checks.notBlank(idempotencyKey, "idempotencyKey");
        Checks.notBlank(operation, "operation");
        Checks.notNull(processedAt, "processedAt");
    }

    public static ProcessedRequest of(String idempotencyKey, String operation, UUID resultId, Instant now) {
        return new ProcessedRequest(UUID.randomUUID(), idempotencyKey, operation, resultId, now);
    }
}
