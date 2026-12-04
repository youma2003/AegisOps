package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Spring Data access to table processed_request. Only {@link JpaProcessedRequestRepository} uses it. */
public interface ProcessedRequestJpaRepository extends JpaRepository<ProcessedRequestEntity, UUID> {

    /** SELECT ... WHERE idempotency_key = ? (unique) */
    Optional<ProcessedRequestEntity> findByIdempotencyKey(String idempotencyKey);
}
