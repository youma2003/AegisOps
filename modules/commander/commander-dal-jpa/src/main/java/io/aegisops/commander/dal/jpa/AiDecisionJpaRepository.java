package io.aegisops.commander.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to the {@code ai_decision} table: Spring writes the SQL from the method names.
 * Internal to this module: only {@link JpaAiDecisionRepository} uses it.
 */
interface AiDecisionJpaRepository extends JpaRepository<AiDecisionEntity, UUID> {

    /** SELECT ... WHERE incident_id = ? (unique: one decision per incident) */
    Optional<AiDecisionEntity> findByIncidentId(UUID incidentId);
}
