package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.TopologyLinkRepository;
import io.aegisops.telemetry.infra.TopologyLink;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * The only owner of {@link TopologyLinkRepository}: add, remove and read {@link TopologyLink}s.
 * A link is never edited (no update): to change it, remove it and add a new one.
 *
 * <p>No business logic here. Checking that both servers exist is the business service's job (it calls
 * ServerCrudService); this class only owns its own table. Owns the transaction boundary.
 */
@Service
@Transactional
public class TopologyLinkCrudService {

    private final TopologyLinkRepository repository;

    public TopologyLinkCrudService(TopologyLinkRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<TopologyLink> findAll() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public TopologyLink getById(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("TopologyLink", id));
    }

    /** Every link where this server is either end; empty list when none. */
    @Transactional(readOnly = true)
    public List<TopologyLink> findByServerId(UUID serverId) {
        return repository.findByServerId(serverId);
    }

    /** Stores a new link. Its id must be unused, and the same (from, to, type) link must not exist yet. */
    public TopologyLink add(TopologyLink link) {
        if (repository.findById(link.id()).isPresent()) {
            throw new ConflictException("TopologyLink " + link.id() + " already exists");
        }
        if (repository.exists(link.fromServerId(), link.toServerId(), link.linkType())) {
            throw new ConflictException("TopologyLink " + link.fromServerId() + " -> " + link.toServerId()
                    + " (" + link.linkType() + ") already exists");
        }
        return repository.save(link);
    }

    public void remove(UUID id) {
        getById(id);
        repository.deleteById(id);
    }
}
