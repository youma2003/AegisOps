package io.aegisops.commander.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to the {@code postmortem} table: Spring writes the SQL from the method names.
 * Internal to this module: only {@link JpaPostmortemRepository} uses it.
 */
interface PostmortemJpaRepository extends JpaRepository<PostmortemEntity, UUID> {

    /** SELECT ... WHERE incident_id = ? (unique: one report per incident) */
    Optional<PostmortemEntity> findByIncidentId(UUID incidentId);
}
