package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AnomalyRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of table anomaly_record (V2__users_blocklist_anomalies_audit.sql).
 * Never leaves shield-dal-jpa: the rest of shield only sees the {@link AnomalyRecord} record.
 */
@Entity
@Table(name = "anomaly_record")
public class AnomalyRecordEntity {

    @Id
    private UUID id;

    @Column(name = "anomaly_id", nullable = false, length = 64)
    private String anomalyId;

    @Column(name = "server_key", nullable = false, length = 64)
    private String serverKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AnomalyType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Severity severity;

    @Column(name = "observed_value", nullable = false)
    private double observedValue;

    @Column(nullable = false)
    private double threshold;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    /** Required by JPA. */
    protected AnomalyRecordEntity() {
    }

    /** A new row for an anomaly that is not in the database yet. */
    static AnomalyRecordEntity newFrom(AnomalyRecord anomaly) {
        AnomalyRecordEntity e = new AnomalyRecordEntity();
        e.id = anomaly.id();
        e.copyFrom(anomaly);
        return e;
    }

    /** Copies the editable fields; id, timestamps and version are managed by JPA. */
    void copyFrom(AnomalyRecord anomaly) {
        this.anomalyId = anomaly.anomalyId();
        this.serverKey = anomaly.serverKey();
        this.type = anomaly.type();
        this.severity = anomaly.severity();
        this.observedValue = anomaly.observedValue();
        this.threshold = anomaly.threshold();
        this.detectedAt = anomaly.detectedAt();
        this.resolvedAt = anomaly.resolvedAt();
    }

    /** Back to the record; its constructor re-checks every rule. */
    AnomalyRecord toRecord() {
        return new AnomalyRecord(id, anomalyId, serverKey, type, severity, observedValue, threshold,
                detectedAt, resolvedAt);
    }
}
