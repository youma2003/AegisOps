package io.aegisops.commander.dal;

import io.aegisops.commander.infra.Postmortem;

import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link Postmortem}s (table {@code postmortem}, one per incident). Owned by PostmortemCrudService.
 *
 * <p>Never throws "not found": it returns an empty Optional and the CRUD service decides.
 */
public interface PostmortemRepository {

    /** The post-mortem of an incident; empty until the AI has written it. */
    Optional<Postmortem> findByIncidentId(UUID incidentId);

    /** Inserts a new post-mortem or updates an existing one (same id); returns what was stored. */
    Postmortem save(Postmortem postmortem);
}
