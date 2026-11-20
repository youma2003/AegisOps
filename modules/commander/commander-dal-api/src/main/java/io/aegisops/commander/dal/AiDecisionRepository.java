package io.aegisops.commander.dal;

import io.aegisops.commander.infra.AiDecision;

import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link AiDecision}s (table {@code ai_decision}, one per incident). Owned by AiDecisionCrudService.
 *
 * <p>Never throws "not found": it returns an empty Optional and the CRUD service decides.
 */
public interface AiDecisionRepository {

    /** The decision of an incident; empty before the incident is diagnosed. */
    Optional<AiDecision> findByIncidentId(UUID incidentId);

    /** Inserts a new decision or updates an existing one (same id); returns what was stored. */
    AiDecision save(AiDecision decision);
}
