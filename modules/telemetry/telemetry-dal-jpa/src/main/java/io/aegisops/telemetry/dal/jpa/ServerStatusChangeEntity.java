
package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.ServerStatusChange;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping of table {@code server_status_history} (see V5__server_status_history.sql). Never leaves this module:
 * callers only see the domain {@link ServerStatusChange}.
 *
 * <p>Append-only: {@link Immutable} makes Hibernate never issue an UPDATE, and {@link Persistable} makes
 * Spring Data always INSERT a new entity (no merge), so a duplicate id fails instead of overwriting history.
 */
@Entity
@Table(name = "server_status_history")
@Immutable
class ServerStatusChangeEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    private UUID serverId;

    @Enumerated(EnumType.STRING)
    private ServerStatus oldStatus;

    @Enumerated(EnumType.STRING)
    private ServerStatus newStatus;

    private String cause;
    private UUID incidentId;
    private Instant changedAt;

    /** Not a column: true until the row is stored or loaded. */
    @Transient
    private boolean newEntity = true;

    /** Required by JPA; not for our code. */
    protected ServerStatusChangeEntity() {
    }

    /** New entity from a domain change (not yet stored). */
    static ServerStatusChangeEntity from(ServerStatusChange change) {
        ServerStatusChangeEntity entity = new ServerStatusChangeEntity();
        entity.id = change.id();
        entity.serverId = change.serverId();
        entity.oldStatus = change.oldStatus();
        entity.newStatus = change.newStatus();
        entity.cause = change.cause();
        entity.incidentId = change.incidentId();
        entity.changedAt = change.changedAt();
        return entity;
    }

    ServerStatusChange toDomain() {
        return new ServerStatusChange(id, serverId, oldStatus, newStatus, cause, incidentId, changedAt);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.newEntity = false;
    }
}