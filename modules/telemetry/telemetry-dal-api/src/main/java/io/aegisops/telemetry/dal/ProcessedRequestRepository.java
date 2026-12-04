package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.ProcessedRequest;

import java.util.Optional;

/**
 * Storage of {@link ProcessedRequest}s, the remediation requests already executed (table {@code processed_request}).
 * Owned by ProcessedRequestCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Append-only: a processed request is never updated nor deleted. Never throws "not found".
 */
public interface ProcessedRequestRepository {

    /** The request already executed with this idempotency key, if any. */
    Optional<ProcessedRequest> findByKey(String idempotencyKey);

    /** Stores a new processed request; a key already stored is refused, never overwritten. Returns what was stored. */
    ProcessedRequest append(ProcessedRequest request);
}
