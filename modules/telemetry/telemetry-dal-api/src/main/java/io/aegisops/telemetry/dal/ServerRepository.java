package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.Server;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link Server}s (table {@code server}). Owned by ServerCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Never throws "not found": it returns an empty Optional and the CRUD service decides.
 */
public interface ServerRepository {

    /** Every server; empty list when there are none. */
    List<Server> findAll();

    /** By database id. */
    Optional<Server> findById(UUID id);

    /** By readable key, e.g. {@code web-01}. */
    Optional<Server> findByKey(String serverKey);

    /** True if a server already uses this key (keys are unique). */
    boolean existsByKey(String serverKey);

    /** Inserts a new server or updates an existing one (same id); returns what was stored. */
    Server save(Server server);

    /** Removes the server; does nothing if the id is unknown. */
    void deleteById(UUID id);
}
