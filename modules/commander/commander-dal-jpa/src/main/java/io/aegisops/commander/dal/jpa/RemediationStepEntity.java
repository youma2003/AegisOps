package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.StepStatus;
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
 * JPA mapping of the {@code remediation_step} table (V2__remediation_step.sql).
 *
 * <p>The link to the incident is a plain {@code incident_id} column, like in the domain record, not a JPA
 * relation: the foreign key fk_step_incident guarantees it, and reading a step never loads its incident.
 * Only {@code status} and {@code attempts} can change once a step is stored; every other column is
 * {@code updatable = false}. Never leaves commander-dal-jpa.
 */
@Entity
@Table(name = "remediation_step")
class RemediationStepEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "incident_id", nullable = false, updatable = false)
    private UUID incidentId;

    @Column(name = "step_order", nullable = false, updatable = false)
    private int stepOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 32)
    private ActionType action;

    @Column(name = "target", nullable = false, updatable = false, length = 64)
    private String target;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private StepStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "compensation_action", updatable = false, length = 32)
    private ActionType compensationAction;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic locking: of two concurrent updates of the same step, the second one fails. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** For JPA only. */
    protected RemediationStepEntity() {
    }

    /** A new row for a step that is not stored yet. */
    static RemediationStepEntity from(RemediationStep step) {
        RemediationStepEntity entity = new RemediationStepEntity();
        entity.id = step.id();
        entity.incidentId = step.incidentId();
        entity.stepOrder = step.stepOrder();
        entity.action = step.action();
        entity.target = step.target();
        entity.compensationAction = step.compensationAction();
        entity.idempotencyKey = step.idempotencyKey();
        entity.copyFrom(step);
        return entity;
    }

    /** Copies what a step can change over the saga: its status and its number of attempts. */
    void copyFrom(RemediationStep step) {
        this.status = step.status();
        this.attempts = step.attempts();
    }

    /** Back to the domain record; its compact constructor re-checks every rule. */
    RemediationStep toRecord() {
        return new RemediationStep(id, incidentId, stepOrder, action, target, status, compensationAction,
                attempts, idempotencyKey);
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
}
