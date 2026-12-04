package io.aegisops.telemetry.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to table {@code chaos_scenario}. Internal to this module: only
 * {@link JpaChaosScenarioRepository} uses it.
 */
interface ChaosScenarioJpaRepository extends JpaRepository<ChaosScenarioEntity, UUID> {

    Optional<ChaosScenarioEntity> findByName(String name);

    boolean existsByName(String name);

    List<ChaosScenarioEntity> findByTargetServerId(UUID targetServerId);
}