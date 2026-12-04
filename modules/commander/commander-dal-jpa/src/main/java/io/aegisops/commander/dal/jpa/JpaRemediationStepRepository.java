package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.dal.RemediationStepRepository;
import io.aegisops.commander.infra.RemediationStep;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link RemediationStepRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link RemediationStepEntity} and the domain {@link RemediationStep}: nothing JPA leaks out.
 */
@Repository
@Transactional(readOnly = true)
class JpaRemediationStepRepository implements RemediationStepRepository {

    private final RemediationStepJpaRepository jpa;

    JpaRemediationStepRepository(RemediationStepJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<RemediationStep> findByIncidentId(UUID incidentId) {
        return jpa.findByIncidentIdOrderByStepOrderAsc(incidentId).stream()
                .map(RemediationStepEntity::toRecord)
                .toList();
    }

    @Override
    public Optional<RemediationStep> findByIdempotencyKey(String idempotencyKey) {
        return jpa.findByIdempotencyKey(idempotencyKey).map(RemediationStepEntity::toRecord);
    }

    /**
     * Same id already stored: updates its status and attempts in place (bumps version). New id: inserts.
     * Flushes right away, so a broken constraint (unknown incident, same position or same idempotency key)
     * fails here, inside save().
     */
    @Override
    @Transactional
    public RemediationStep save(RemediationStep step) {
        RemediationStepEntity entity = jpa.findById(step.id())
                .map(existing -> {
                    existing.copyFrom(step);
                    return existing;
                })
                .orElseGet(() -> RemediationStepEntity.from(step));
        return jpa.saveAndFlush(entity).toRecord();
    }
}
