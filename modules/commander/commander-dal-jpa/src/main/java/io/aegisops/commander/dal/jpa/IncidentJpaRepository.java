package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.IncidentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to the {@code incident} table: Spring writes the SQL from the method names.
 * Internal to this module: only {@link JpaIncidentRepository} uses it.
 */
interface IncidentJpaRepository extends JpaRepository<IncidentEntity, UUID> {

    /** SELECT ... ORDER BY opened_at DESC */
    List<IncidentEntity> findAllByOrderByOpenedAtDesc();

    /** SELECT ... WHERE status = ? ORDER BY opened_at DESC */
    List<IncidentEntity> findByStatusOrderByOpenedAtDesc(IncidentStatus status);

    /** SELECT ... WHERE anomaly_id = ? (unique) */
    Optional<IncidentEntity> findByAnomalyId(String anomalyId);
}
