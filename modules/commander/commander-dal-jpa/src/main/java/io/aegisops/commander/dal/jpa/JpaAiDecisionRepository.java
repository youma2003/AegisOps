package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.dal.AiDecisionRepository;
import io.aegisops.commander.infra.AiDecision;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * {@link AiDecisionRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link AiDecisionEntity} and the domain {@link AiDecision}: nothing JPA leaks out.
 */
@Repository
@Transactional(readOnly = true)
class JpaAiDecisionRepository implements AiDecisionRepository {

    private final AiDecisionJpaRepository jpa;

    JpaAiDecisionRepository(AiDecisionJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<AiDecision> findByIncidentId(UUID incidentId) {
        return jpa.findByIncidentId(incidentId).map(AiDecisionEntity::toRecord);
    }

    /**
     * Same id already stored: updates it in place (bumps version). New id: inserts.
     * Flushes right away, so a broken constraint (unknown incident, a second decision for the same incident)
     * fails here, inside save().
     */
    @Override
    @Transactional
    public AiDecision save(AiDecision decision) {
        AiDecisionEntity entity = jpa.findById(decision.id())
                .map(existing -> {
                    existing.copyFrom(decision);
                    return existing;
                })
                .orElseGet(() -> AiDecisionEntity.from(decision));
        return jpa.saveAndFlush(entity).toRecord();
    }
}
