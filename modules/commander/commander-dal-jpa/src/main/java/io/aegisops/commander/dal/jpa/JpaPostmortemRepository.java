package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.dal.PostmortemRepository;
import io.aegisops.commander.infra.Postmortem;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * {@link PostmortemRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link PostmortemEntity} and the domain {@link Postmortem}: nothing JPA leaks out.
 */
@Repository
@Transactional(readOnly = true)
class JpaPostmortemRepository implements PostmortemRepository {

    private final PostmortemJpaRepository jpa;

    JpaPostmortemRepository(PostmortemJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<Postmortem> findByIncidentId(UUID incidentId) {
        return jpa.findByIncidentId(incidentId).map(PostmortemEntity::toRecord);
    }

    /**
     * Same id already stored: replaces its Markdown in place (bumps version). New id: inserts.
     * Flushes right away, so a broken constraint (unknown incident, a second report for the same incident)
     * fails here, inside save().
     */
    @Override
    @Transactional
    public Postmortem save(Postmortem postmortem) {
        PostmortemEntity entity = jpa.findById(postmortem.id())
                .map(existing -> {
                    existing.copyFrom(postmortem);
                    return existing;
                })
                .orElseGet(() -> PostmortemEntity.from(postmortem));
        return jpa.saveAndFlush(entity).toRecord();
    }
}
