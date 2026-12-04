package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.ServerRepository;
import io.aegisops.telemetry.infra.Server;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * The only owner of {@link ServerRepository}: add, update, remove and read {@link Server}s.
 *
 * <p>No business logic here (business services decide <em>why</em> a server changes; this class only stores it).
 * Owns the transaction boundary and turns "absent" / "already there" into {@link NotFoundException} /
 * {@link ConflictException}.
 */
@Service
@Transactional
public class ServerCrudService {

    private final ServerRepository repository;

    public ServerCrudService(ServerRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<Server> findAll() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public Server getById(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Server", id));
    }

    @Transactional(readOnly = true)
    public Server getByKey(String serverKey) {
        return repository.findByKey(serverKey).orElseThrow(() -> new NotFoundException("Server", serverKey));
    }

    /** Stores a new server. Its id and its key must both be unused. */
    public Server add(Server server) {
        if (repository.findById(server.id()).isPresent()) {
            throw new ConflictException("Server " + server.id() + " already exists");
        }
        if (repository.existsByKey(server.serverKey())) {
            throw new ConflictException("Server " + server.serverKey() + " already exists");
        }
        return repository.save(server);
    }

    /** Replaces an existing server (same id). A new key must not be used by another server. */
    public Server update(Server server) {
        Server existing = getById(server.id());
        boolean keyChanged = !existing.serverKey().equals(server.serverKey());
        if (keyChanged && repository.existsByKey(server.serverKey())) {
            throw new ConflictException("Server " + server.serverKey() + " already exists");
        }
        return repository.save(server);
    }

    /**
     * Removes the server. The database refuses while links, scenarios or history still point to it
     * (ON DELETE RESTRICT): the business service removes those first.
     */
    public void remove(UUID id) {
        getById(id);
        repository.deleteById(id);
    }
}
