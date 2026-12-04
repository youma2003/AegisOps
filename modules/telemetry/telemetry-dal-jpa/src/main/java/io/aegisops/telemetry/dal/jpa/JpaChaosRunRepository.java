package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.dal.ChaosRunRepository;
import io.aegisops.telemetry.infra.ChaosRun;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link ChaosRunRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link ChaosRunEntity} and the domain {@link ChaosRun}; nothing JPA leaks out.
 * No transactions here: the boundary belongs to ChaosRunCrudService.
 */
@Repository
class JpaChaosRunRepository implements ChaosRunRepository {

    private final ChaosRunJpaRepository jpa;

    JpaChaosRunRepository(ChaosRunJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<ChaosRun> findAll() {
        return jpa.findAll().stream().map(ChaosRunEntity::toDomain).toList();
    }

    @Override
    public Optional<ChaosRun> findById(UUID id) {
        return jpa.findById(id).map(ChaosRunEntity::toDomain);
    }

    @Override
    public List<ChaosRun> findByScenarioId(UUID scenarioId) {
        return jpa.findByScenarioId(scenarioId).stream().map(ChaosRunEntity::toDomain).toList();
    }

    @Override
    public Optional<ChaosRun> findActiveByScenarioId(UUID scenarioId) {
        return jpa.findByScenarioIdAndStatus(scenarioId, ChaosRunStatus.RUNNING).map(ChaosRunEntity::toDomain);
    }

    @Override
    public Optional<ChaosRun> findActiveByChaosId(String chaosId) {
        return jpa.findByChaosIdAndStatus(chaosId, ChaosRunStatus.RUNNING).map(ChaosRunEntity::toDomain);
    }

    @Override
    public ChaosRun save(ChaosRun run) {
        ChaosRunEntity entity = jpa.findById(run.id())
                .map(existing -> {
                    existing.copyFrom(run);
                    return existing;
                })
                .orElseGet(() -> ChaosRunEntity.from(run));
        return jpa.save(entity).toDomain();
    }

    @Override
    public void deleteById(UUID id) {
        jpa.deleteById(id);
    }
}