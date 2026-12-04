package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.AiDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping of the {@code ai_decision} table (V4__ai_decision.sql). The link to the incident is a plain
 * {@code incident_id} column, guaranteed by the foreign key. Never leaves commander-dal-jpa.
 */
@Entity
@Table(name = "ai_decision")
class AiDecisionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "incident_id", nullable = false, updatable = false)
    private UUID incidentId;

    @Column(name = "model", nullable = false, length = 64)
    private String model;

    @Column(name = "runbook_id", length = 16)
    private String runbookId;

    @Column(name = "root_cause", nullable = false, columnDefinition = "TEXT")
    private String rootCause;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "fallback_used", nullable = false)
    private boolean fallbackUsed;

    @Column(name = "raw_json", columnDefinition = "TEXT")
    private String rawJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** For JPA only. */
    protected AiDecisionEntity() {
    }

    /** A new row for a decision that is not stored yet. */
    static AiDecisionEntity from(AiDecision decision) {
        AiDecisionEntity entity = new AiDecisionEntity();
        entity.id = decision.id();
        entity.incidentId = decision.incidentId();
        entity.copyFrom(decision);
        return entity;
    }

    /** Copies everything a decision carries, except its id and its incident. */
    void copyFrom(AiDecision decision) {
        this.model = decision.model();
        this.runbookId = decision.runbookId();
        this.rootCause = decision.rootCause();
        this.confidence = decision.confidence();
        this.latencyMs = decision.latencyMs();
        this.fallbackUsed = decision.fallbackUsed();
        this.rawJson = decision.rawJson();
    }

    /** Back to the domain record; its compact constructor re-checks every rule. */
    AiDecision toRecord() {
        return new AiDecision(id, incidentId, model, runbookId, rootCause, confidence, latencyMs, fallbackUsed, rawJson);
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
