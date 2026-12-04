package io.aegisops.commander.dal;

import io.aegisops.commander.infra.RemediationStep;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link RemediationStep}s (table {@code remediation_step}, N-1 incident). Owned by RemediationStepCrudService.
 *
 * <p>The saga state is persisted here: after a restart, the saga resumes from the stored step statuses.
 * Never throws "not found": it returns an empty Optional or an empty list.
 */
public interface RemediationStepRepository {

    /** The steps of an incident, ordered by step order; empty list while no plan exists yet. */
    List<RemediationStep> findByIncidentId(UUID incidentId);

    /** By idempotency key ({@code incidentId-stepOrder}, unique), to detect a step already executed. */
    Optional<RemediationStep> findByIdempotencyKey(String idempotencyKey);

    /** Inserts a new step or updates an existing one (same id); returns what was stored. */
    RemediationStep save(RemediationStep step);
}
