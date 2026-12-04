package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.dal.ServerStatusHistoryRepository;
import io.aegisops.telemetry.infra.ServerStatusChange;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * {@link ServerStatusHistoryRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link ServerStatusChangeEntity} and the domain {@link ServerStatusChange}; nothing JPA leaks out.
 * No transactions here: the boundary belongs to ServerStatusHistoryCrudService.
 */
@Repository
class JpaServerStatusHistoryRepository implements ServerStatusHistoryRepository {

    private final ServerStatusChangeJpaRepository jpa;

    JpaServerStatusHistoryRepository(ServerStatusChangeJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<ServerStatusChange> findByServerId(UUID serverId) {
        return jpa.findByServerIdOrderByChangedAtAsc(serverId).stream().map(ServerStatusChangeEntity::toDomain).toList();
    }

    @Override
    public List<ServerStatusChange> findByIncidentId(UUID incidentId) {
        return jpa.findByIncidentIdOrderByChangedAtAsc(incidentId).stream().map(ServerStatusChangeEntity::toDomain).toList();
    }

    @Override
    public ServerStatusChange append(ServerStatusChange change) {
        return jpa.save(ServerStatusChangeEntity.from(change)).toDomain();
    }

    @Override
    public void deleteByServerId(UUID serverId) {
        jpa.deleteByServerId(serverId);
    }
}