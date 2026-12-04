package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.IncidentRepository;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.error.NotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * CRUD service of incidents: the only class that uses {@link IncidentRepository}.
 * Turns "not found" into a 404 and checks the arguments (400); holds no business rule.
 */
@Service
class IncidentCrudService {

    private final IncidentRepository repository;

    IncidentCrudService(IncidentRepository repository) {
        this.repository = repository;
    }

    List<Incident> findAll() {
        return repository.findAll();
    }

    List<Incident> findByStatus(IncidentStatus status) {
        Checks.notNull(status, "status");
        return repository.findByStatus(status);
    }

    Optional<Incident> findByAnomalyId(String anomalyId) {
        Checks.notBlank(anomalyId, "anomalyId");
        return repository.findByAnomalyId(anomalyId);
    }

    /** @throws NotFoundException (404) if there is no such incident */
    Incident get(UUID incidentId) {
        Checks.notNull(incidentId, "incidentId");
        return repository.findById(incidentId).orElseThrow(() -> new NotFoundException("Incident", incidentId));
    }

    Incident save(Incident incident) {
        return repository.save(incident);
    }
}
