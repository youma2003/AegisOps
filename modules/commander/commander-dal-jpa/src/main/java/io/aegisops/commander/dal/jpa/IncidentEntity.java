package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping of the {@code incident} table (V1__init.sql).
 *
 * <p>Mutable, as JPA requires, and never leaves commander-dal-jpa: the rest of the module only sees the immutable
 * {@link Incident} record, through {@link #from(Incident)}, {@link #copyFrom(Incident)} and {@link #toRecord()}.
 */
@Entity
@Table(name = "incident")
class IncidentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "anomaly_id", nullable = false, updatable = false, length = 64)
    private String anomalyId;

    @Column(name = "server_key", nullable = false, length = 64)
    private String serverKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 32)
    private AnomalyType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 16)
    private Severity severity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private IncidentStatus status;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic locking: of two concurrent updates of the same incident, the second one fails. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** For JPA only. */
    protected IncidentEntity() {
    }

    /** A new row for a record that is not stored yet. */
    static IncidentEntity from(Incident incident) {
        IncidentEntity entity = new IncidentEntity();
        entity.id = incident.id();
        entity.anomalyId = incident.anomalyId();
        entity.copyFrom(incident);
        return entity;
    }

    /** Copies the fields a record can change; id, anomalyId, createdAt and version are kept. */
    void copyFrom(Incident incident) {
        this.serverKey = incident.serverKey();
        this.type = incident.type();
        this.severity = incident.severity();
        this.status = incident.status();
        this.openedAt = incident.openedAt();
        this.resolvedAt = incident.resolvedAt();
    }

    /** Back to the domain record; its compact constructor re-checks every rule. */
    Incident toRecord() {
        return new Incident(id, anomalyId, serverKey, type, severity, status, openedAt, resolvedAt);
    }

    @PrePersist
    void onInsert() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    UUID getId() {
        return id;
    }
}
