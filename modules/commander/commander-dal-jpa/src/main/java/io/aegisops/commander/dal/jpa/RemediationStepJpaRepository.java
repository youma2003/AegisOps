package io.aegisops.commander.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to the {@code remediation_step} table: Spring writes the SQL from the method names.
 * Both queries use the indexes of the UNIQUE constraints of V2__remediation_step.sql.
 * Internal to this module: only {@link JpaRemediationStepRepository} uses it.
 */
interface RemediationStepJpaRepository extends JpaRepository<RemediationStepEntity, UUID> {

    /** SELECT ... WHERE incident_id = ? ORDER BY step_order ASC */
    List<RemediationStepEntity> findByIncidentIdOrderByStepOrderAsc(UUID incidentId);

    /** SELECT ... WHERE idempotency_key = ? (unique) */
    Optional<RemediationStepEntity> findByIdempotencyKey(String idempotencyKey);
}
