package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AnomalyRecord;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One row of table anomaly_record (V2), with its suspect IPs in table anomaly_suspect_ip (V3).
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

    /** Table anomaly_suspect_ip (V3), loaded with the record; {@code position} keeps the engine's order. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "anomaly_suspect_ip", joinColumns = @JoinColumn(name = "anomaly_record_id"))
    @OrderColumn(name = "position")
    @Column(name = "ip", nullable = false, length = 45)
    private List<String> suspectIps = new ArrayList<>();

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
        if (!this.suspectIps.equals(anomaly.suspectIps())) {
            // Same list object, so Hibernate tracks the change; untouched when equal (no needless rewrite).
            this.suspectIps.clear();
            this.suspectIps.addAll(anomaly.suspectIps());
        }
        this.detectedAt = anomaly.detectedAt();
        this.resolvedAt = anomaly.resolvedAt();
    }

    /** Back to the record; its constructor re-checks every rule. */
    AnomalyRecord toRecord() {
        return new AnomalyRecord(id, anomalyId, serverKey, type, severity, observedValue, threshold,
                suspectIps, detectedAt, resolvedAt);
    }
}
