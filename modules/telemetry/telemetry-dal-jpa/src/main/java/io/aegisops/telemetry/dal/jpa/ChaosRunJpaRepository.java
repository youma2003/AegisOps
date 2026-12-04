package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ChaosRunStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to table {@code chaos_run}. Internal to this module: only
 * {@link JpaChaosRunRepository} uses it.
 */
interface ChaosRunJpaRepository extends JpaRepository<ChaosRunEntity, UUID> {

    List<ChaosRunEntity> findByScenarioId(UUID scenarioId);

    Optional<ChaosRunEntity> findByScenarioIdAndStatus(UUID scenarioId, ChaosRunStatus status);

    Optional<ChaosRunEntity> findByChaosIdAndStatus(String chaosId, ChaosRunStatus status);
}