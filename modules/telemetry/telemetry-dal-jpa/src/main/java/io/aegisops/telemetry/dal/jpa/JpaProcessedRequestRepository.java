package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.dal.ProcessedRequestRepository;
import io.aegisops.telemetry.infra.ProcessedRequest;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * {@link ProcessedRequestRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link ProcessedRequestEntity} and the domain {@link ProcessedRequest}; nothing JPA leaks out.
 * No transactions here: the boundary belongs to ProcessedRequestCrudService.
 */
@Repository
class JpaProcessedRequestRepository implements ProcessedRequestRepository {

    private final ProcessedRequestJpaRepository jpa;

    JpaProcessedRequestRepository(ProcessedRequestJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<ProcessedRequest> findByKey(String idempotencyKey) {
        return jpa.findById(idempotencyKey).map(ProcessedRequestEntity::toDomain);
    }

    @Override
    public ProcessedRequest append(ProcessedRequest request) {
        return jpa.save(ProcessedRequestEntity.from(request)).toDomain();
    }
}
