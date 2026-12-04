package io.aegisops.commander.dal;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link Incident}s (table {@code incident}). Owned by IncidentCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Never throws "not found": it returns an empty Optional and the CRUD service decides.
 * No delete: incidents are kept for the audit and the post-mortems.
 */
public interface IncidentRepository {

    /** Every incident, newest first; empty list when there are none. */
    List<Incident> findAll();

    /** Incidents in the given status, newest first. */
    List<Incident> findByStatus(IncidentStatus status);

    /** By database id. */
    Optional<Incident> findById(UUID id);

    /**
     * By the anomaly that opened it ({@code anomaly_id} is unique: one anomaly gives at most one incident).
     * Used to make opening an incident idempotent when the same alert arrives twice.
     */
    Optional<Incident> findByAnomalyId(String anomalyId);

    /** Inserts a new incident or updates an existing one (same id); returns what was stored. */
    Incident save(Incident incident);
}
