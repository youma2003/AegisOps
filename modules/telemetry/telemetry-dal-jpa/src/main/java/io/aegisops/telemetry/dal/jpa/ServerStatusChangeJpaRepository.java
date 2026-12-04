package io.aegisops.telemetry.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data access to table {@code server_status_history}. Internal to this module: only
 * {@link JpaServerStatusHistoryRepository} uses it.
 */
interface ServerStatusChangeJpaRepository extends JpaRepository<ServerStatusChangeEntity, UUID> {

    List<ServerStatusChangeEntity> findByServerIdOrderByChangedAtAsc(UUID serverId);

    List<ServerStatusChangeEntity> findByIncidentIdOrderByChangedAtAsc(UUID incidentId);

    /** One bulk DELETE statement; runs inside the caller's transaction (ServerStatusHistoryCrudService). */
    @Modifying
    @Query("delete from ServerStatusChangeEntity e where e.serverId = :serverId")
    void deleteByServerId(@Param("serverId") UUID serverId);
}