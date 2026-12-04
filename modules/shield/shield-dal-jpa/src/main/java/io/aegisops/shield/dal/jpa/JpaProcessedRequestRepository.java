package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.dal.api.ProcessedRequestRepository;
import io.aegisops.shield.infra.ProcessedRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Implements {@link ProcessedRequestRepository} with JPA. Takes and returns {@link ProcessedRequest} records only. */
@Repository
public class JpaProcessedRequestRepository implements ProcessedRequestRepository {

    private final ProcessedRequestJpaRepository jpa;

    public JpaProcessedRequestRepository(ProcessedRequestJpaRepository jpa) {
        this.jpa = jpa;
    }

    /** Insert only; flushes right away, so a key already stored fails here, inside save(). */
    @Override
    @Transactional
    public ProcessedRequest save(ProcessedRequest request) {
        return jpa.saveAndFlush(ProcessedRequestEntity.from(request)).toRecord();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProcessedRequest> findByIdempotencyKey(String idempotencyKey) {
        return jpa.findByIdempotencyKey(idempotencyKey).map(ProcessedRequestEntity::toRecord);
    }
}
