package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.dal.ChaosScenarioRepository;
import io.aegisops.telemetry.infra.ChaosScenario;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link ChaosScenarioRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link ChaosScenarioEntity} and the domain {@link ChaosScenario}; nothing JPA leaks out.
 * No transactions here: the boundary belongs to ChaosScenarioCrudService.
 */
@Repository
class JpaChaosScenarioRepository implements ChaosScenarioRepository {

    private final ChaosScenarioJpaRepository jpa;

    JpaChaosScenarioRepository(ChaosScenarioJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<ChaosScenario> findAll() {
        return jpa.findAll().stream().map(ChaosScenarioEntity::toDomain).toList();
    }

    @Override
    public Optional<ChaosScenario> findById(UUID id) {
        return jpa.findById(id).map(ChaosScenarioEntity::toDomain);
    }

    @Override
    public Optional<ChaosScenario> findByName(String name) {
        return jpa.findByName(name).map(ChaosScenarioEntity::toDomain);
    }

    @Override
    public boolean existsByName(String name) {
        return jpa.existsByName(name);
    }

    @Override
    public List<ChaosScenario> findByTargetServerId(UUID serverId) {
        return jpa.findByTargetServerId(serverId).stream().map(ChaosScenarioEntity::toDomain).toList();
    }

    @Override
    public ChaosScenario save(ChaosScenario scenario) {
        ChaosScenarioEntity entity = jpa.findById(scenario.id())
                .map(existing -> {
                    existing.copyFrom(scenario);
                    return existing;
                })
                .orElseGet(() -> ChaosScenarioEntity.from(scenario));
        return jpa.save(entity).toDomain();
    }

    @Override
    public void deleteById(UUID id) {
        jpa.deleteById(id);
    }
}