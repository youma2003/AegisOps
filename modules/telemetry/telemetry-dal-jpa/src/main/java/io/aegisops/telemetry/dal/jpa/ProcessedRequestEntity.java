package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ProcessedRequest;
import io.aegisops.telemetry.infra.RemediationOperation;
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
 * JPA mapping of table {@code processed_request} (see V6__processed_request.sql). Never leaves this module:
 * callers only see the domain {@link ProcessedRequest}.
 *
 * <p>Append-only, like ServerStatusChangeEntity: {@link Immutable} (never an UPDATE) and {@link Persistable}
 * (always an INSERT), so a key already stored fails on the primary key instead of being overwritten.
 */
@Entity
@Table(name = "processed_request")
@Immutable
class ProcessedRequestEntity implements Persistable<String> {

    @Id
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    private RemediationOperation operation;

    private String serverKey;
    private boolean success;
    private String message;
    private UUID actionId;
    private Instant createdAt;

    /** Not a column: true until the row is stored or loaded. */
    @Transient
    private boolean newEntity = true;

    /** Required by JPA; not for our code. */
    protected ProcessedRequestEntity() {
    }

    static ProcessedRequestEntity from(ProcessedRequest request) {
        ProcessedRequestEntity entity = new ProcessedRequestEntity();
        entity.idempotencyKey = request.idempotencyKey();
        entity.operation = request.operation();
        entity.serverKey = request.serverKey();
        entity.success = request.success();
        entity.message = request.message();
        entity.actionId = request.actionId();
        entity.createdAt = request.createdAt();
        return entity;
    }

    ProcessedRequest toDomain() {
        return new ProcessedRequest(idempotencyKey, operation, serverKey, success, message, actionId, createdAt);
    }

    @Override
    public String getId() {
        return idempotencyKey;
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
