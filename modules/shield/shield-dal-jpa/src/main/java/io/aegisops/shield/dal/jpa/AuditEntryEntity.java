package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.AuditEntry;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of table audit_entry (V2__users_blocklist_anomalies_audit.sql). Append-only:
 * {@link Immutable} stops Hibernate from ever writing an UPDATE, and {@link #isNew()} is always true, so
 * Spring Data always INSERTs (an id already stored fails instead of overwriting the line).
 */
@Entity
@Immutable
@Table(name = "audit_entry")
public class AuditEntryEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(nullable = false, length = 64)
    private String actor;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(length = 255)
    private String target;

    /** JSON text in Java, jsonb in PostgreSQL: the cast on write turns the text parameter into jsonb. */
    @Column(columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String details;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(nullable = false)
    private Instant at;

    /** Required by JPA. */
    protected AuditEntryEntity() {
    }

    static AuditEntryEntity from(AuditEntry entry) {
        AuditEntryEntity e = new AuditEntryEntity();
        e.id = entry.id();
        e.actor = entry.actor();
        e.action = entry.action();
        e.target = entry.target();
        e.details = entry.detailsJson();
        e.traceId = entry.traceId();
        e.at = entry.at();
        return e;
    }

    /**
     * Back to the record. PostgreSQL stores jsonb in its own form, so {@code detailsJson} comes back with the
     * same content but maybe different spacing or key order.
     */
    AuditEntry toRecord() {
        return new AuditEntry(id, actor, action, target, details, traceId, at);
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Always a new line: never merged into an existing one. */
    @Override
    public boolean isNew() {
        return true;
    }
}
