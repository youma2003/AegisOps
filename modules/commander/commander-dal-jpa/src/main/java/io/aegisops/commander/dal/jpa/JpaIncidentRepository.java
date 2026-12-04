package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.dal.IncidentRepository;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link IncidentRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link IncidentEntity} and the domain {@link Incident}: nothing JPA leaks out.
 */
@Repository
@Transactional(readOnly = true)
class JpaIncidentRepository implements IncidentRepository {

    private final IncidentJpaRepository jpa;

    JpaIncidentRepository(IncidentJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<Incident> findAll() {
        return jpa.findAllByOrderByOpenedAtDesc().stream().map(IncidentEntity::toRecord).toList();
    }

    @Override
    public List<Incident> findByStatus(IncidentStatus status) {
        return jpa.findByStatusOrderByOpenedAtDesc(status).stream().map(IncidentEntity::toRecord).toList();
    }

    @Override
    public Optional<Incident> findById(UUID id) {
        return jpa.findById(id).map(IncidentEntity::toRecord);
    }

    @Override
    public Optional<Incident> findByAnomalyId(String anomalyId) {
        return jpa.findByAnomalyId(anomalyId).map(IncidentEntity::toRecord);
    }

    /**
     * Same id already stored: updates that row in place (keeps created_at, bumps version). New id: inserts.
     * Flushes right away, so a broken constraint (e.g. the same anomaly twice) fails here, inside save(),
     * even when the caller runs a bigger transaction.
     */
    @Override
    @Transactional
    public Incident save(Incident incident) {
        IncidentEntity entity = jpa.findById(incident.id())
                .map(existing -> {
                    existing.copyFrom(incident);
                    return existing;
                })
                .orElseGet(() -> IncidentEntity.from(incident));
        return jpa.saveAndFlush(entity).toRecord();
    }
}
