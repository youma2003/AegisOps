package io.aegisops.telemetry.service.crud;

import io.aegisops.telemetry.dal.ServerStatusHistoryRepository;
import io.aegisops.telemetry.infra.ServerStatusChange;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * The only owner of {@link ServerStatusHistoryRepository}: the audit log of server statuses.
 *
 * <p>Append-only, like its repository: no update and no single-line delete. Lists are oldest first.
 * No business logic here: ServerService decides when a status changes and appends the line in the same
 * transaction as the server update. Owns the transaction boundary.
 *
 * <p>No "already exists" check on append: the repository cannot look a line up by id. A duplicate id is refused by
 * the primary key (the storage always INSERTs), so history is never overwritten.
 */
@Service
@Transactional
public class ServerStatusHistoryCrudService {

    private final ServerStatusHistoryRepository repository;

    public ServerStatusHistoryCrudService(ServerStatusHistoryRepository repository) {
        this.repository = repository;
    }

    /** The whole history of this server, oldest first; empty list when it never changed. */
    @Transactional(readOnly = true)
    public List<ServerStatusChange> findByServerId(UUID serverId) {
        return repository.findByServerId(serverId);
    }

    /** Every change caused by this commander incident, across servers, oldest first (post-mortem timeline). */
    @Transactional(readOnly = true)
    public List<ServerStatusChange> findByIncidentId(UUID incidentId) {
        return repository.findByIncidentId(incidentId);
    }

    public ServerStatusChange append(ServerStatusChange change) {
        return repository.append(change);
    }

    /**
     * Removes the whole history of this server, only as part of removing the server itself (the business service
     * calls this before ServerCrudService.remove, because of ON DELETE RESTRICT). No history is not an error.
     */
    public void removeAllOf(UUID serverId) {
        repository.deleteByServerId(serverId);
    }
}
