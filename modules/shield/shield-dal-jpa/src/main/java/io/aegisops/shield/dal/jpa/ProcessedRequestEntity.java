package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.ProcessedRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of table processed_request (V3__suspect_ips_and_processed_request.sql).
 * Never leaves shield-dal-jpa: the rest of shield only sees the {@link ProcessedRequest} record.
 */
@Entity
@Table(name = "processed_request")
public class ProcessedRequestEntity {

    @Id
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(nullable = false, length = 32)
    private String operation;

    @Column(name = "result_id")
    private UUID resultId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save: Spring Data then INSERTs, so a duplicate key fails instead of merging. */
    @Version
    private Long version;

    /** Required by JPA. */
    protected ProcessedRequestEntity() {
    }

    static ProcessedRequestEntity from(ProcessedRequest request) {
        ProcessedRequestEntity e = new ProcessedRequestEntity();
        e.id = request.id();
        e.idempotencyKey = request.idempotencyKey();
        e.operation = request.operation();
        e.resultId = request.resultId();
        e.processedAt = request.processedAt();
        return e;
    }

    ProcessedRequest toRecord() {
        return new ProcessedRequest(id, idempotencyKey, operation, resultId, processedAt);
    }
}
