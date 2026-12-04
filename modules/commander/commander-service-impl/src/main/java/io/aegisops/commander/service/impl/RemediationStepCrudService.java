package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.RemediationStepRepository;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.core.infra.Checks;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** CRUD service of remediation steps: the only class that uses {@link RemediationStepRepository}. */
@Service
class RemediationStepCrudService {

    private final RemediationStepRepository repository;

    RemediationStepCrudService(RemediationStepRepository repository) {
        this.repository = repository;
    }

    /** The steps of an incident, ordered by step order; empty while no plan exists. */
    List<RemediationStep> listByIncident(UUID incidentId) {
        Checks.notNull(incidentId, "incidentId");
        return repository.findByIncidentId(incidentId);
    }

    Optional<RemediationStep> findByIdempotencyKey(String idempotencyKey) {
        Checks.notBlank(idempotencyKey, "idempotencyKey");
        return repository.findByIdempotencyKey(idempotencyKey);
    }

    RemediationStep save(RemediationStep step) {
        return repository.save(step);
    }
}
