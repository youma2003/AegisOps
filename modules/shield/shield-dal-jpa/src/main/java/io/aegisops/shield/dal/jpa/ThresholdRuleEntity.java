package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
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
 * One row of table threshold_rule (V1__init.sql). Mutable, because JPA needs it;
 * it never leaves shield-dal-jpa: the rest of shield only sees the {@link ThresholdRule} record.
 */
@Entity
@Table(name = "threshold_rule")
public class ThresholdRuleEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Metric metric;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Operator operator;

    @Column(nullable = false)
    private double value;

    @Column(name = "window_s", nullable = false)
    private int windowS;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Severity severity;

    @Enumerated(EnumType.STRING)
    @Column(name = "anomaly_type", nullable = false)
    private AnomalyType anomalyType;

    @Column(nullable = false)
    private boolean enabled;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until the first save: that is how Spring Data knows the row is new (INSERT, not UPDATE). */
    @Version
    private Long version;

    /** Required by JPA, which creates the object first and fills the fields after. */
    protected ThresholdRuleEntity() {
    }

    /** A new row for a rule that is not in the database yet. */
    static ThresholdRuleEntity newFrom(ThresholdRule rule) {
        ThresholdRuleEntity e = new ThresholdRuleEntity();
        e.id = rule.id();
        e.copyFrom(rule);
        return e;
    }

    /** Copies the editable fields; id, timestamps and version are managed by JPA. */
    void copyFrom(ThresholdRule rule) {
        this.metric = rule.metric();
        this.operator = rule.operator();
        this.value = rule.value();
        this.windowS = rule.windowS();
        this.severity = rule.severity();
        this.anomalyType = rule.anomalyType();
        this.enabled = rule.enabled();
    }

    /** Back to the record; its constructor re-checks every rule. */
    ThresholdRule toRecord() {
        return new ThresholdRule(id, metric, operator, value, windowS, severity, anomalyType, enabled);
    }
}
