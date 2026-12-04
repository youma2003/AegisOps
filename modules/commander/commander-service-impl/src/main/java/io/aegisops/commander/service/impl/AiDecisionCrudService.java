package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.AiDecisionRepository;
import io.aegisops.commander.infra.AiDecision;
import io.aegisops.core.infra.Checks;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/** CRUD service of AI decisions: the only class that uses {@link AiDecisionRepository}. */
@Service
class AiDecisionCrudService {

    private final AiDecisionRepository repository;

    AiDecisionCrudService(AiDecisionRepository repository) {
        this.repository = repository;
    }

    /** Empty before the incident is diagnosed: that is normal, not an error. */
    Optional<AiDecision> findByIncident(UUID incidentId) {
        Checks.notNull(incidentId, "incidentId");
        return repository.findByIncidentId(incidentId);
    }

    AiDecision save(AiDecision decision) {
        return repository.save(decision);
    }
}
