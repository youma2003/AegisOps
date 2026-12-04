package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.PostmortemRepository;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.error.NotFoundException;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** CRUD service of post-mortems: the only class that uses {@link PostmortemRepository}. */
@Service
class PostmortemCrudService {

    private final PostmortemRepository repository;

    PostmortemCrudService(PostmortemRepository repository) {
        this.repository = repository;
    }

    java.util.Optional<Postmortem> findByIncident(UUID incidentId) {
        Checks.notNull(incidentId, "incidentId");
        return repository.findByIncidentId(incidentId);
    }

    /** @throws NotFoundException (404) if the report of this incident is not written yet */
    Postmortem getByIncident(UUID incidentId) {
        Checks.notNull(incidentId, "incidentId");
        return repository.findByIncidentId(incidentId)
                .orElseThrow(() -> new NotFoundException("Post-mortem of incident", incidentId));
    }

    Postmortem save(Postmortem postmortem) {
        return repository.save(postmortem);
    }
}
