package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.ServerStatusChange;

import java.util.List;
import java.util.UUID;

/**
 * Storage of {@link ServerStatusChange}s, the audit log of server statuses (table {@code server_status_history}).
 * Owned by ServerStatusHistoryCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Append-only: a line of history is never updated nor deleted on its own. Lists are oldest first.
 */
public interface ServerStatusHistoryRepository {

    /** The whole history of this server; empty list when it never changed. */
    List<ServerStatusChange> findByServerId(UUID serverId);

    /** Every change caused by this commander incident, across servers; empty list when none. */
    List<ServerStatusChange> findByIncidentId(UUID incidentId);
    /** Stores a new line of history; returns what was stored. */
    ServerStatusChange append(ServerStatusChange change);

    /** Removes the whole history of this server, only when the server itself is being removed. */
    void deleteByServerId(UUID serverId);
}