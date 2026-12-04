package io.aegisops.shield.dal.api;

import io.aegisops.shield.infra.ProcessedRequest;

import java.util.Optional;

/**
 * Stores the AI requests already handled (table processed_request), for idempotency.
 * Implemented by shield-dal-jpa; used by the blocklist service in shield-service-impl.
 */
public interface ProcessedRequestRepository {

    /** Inserts the request. A key already stored is refused by the database. Returns what was saved. */
    ProcessedRequest save(ProcessedRequest request);

    /** The request with this idempotencyKey (unique), or an empty Optional if it was never seen. */
    Optional<ProcessedRequest> findByIdempotencyKey(String idempotencyKey);
}
