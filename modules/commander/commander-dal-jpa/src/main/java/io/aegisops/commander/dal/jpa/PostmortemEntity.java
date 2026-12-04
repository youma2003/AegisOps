package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.Postmortem;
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
 * JPA mapping of the {@code postmortem} table (V5__postmortem.sql). The link to the incident is a plain
 * {@code incident_id} column, guaranteed by the foreign key. A regenerated report replaces the Markdown in place.
 * Never leaves commander-dal-jpa.
 */
@Entity
@Table(name = "postmortem")
class PostmortemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "incident_id", nullable = false, updatable = false)
    private UUID incidentId;

    @Column(name = "markdown", nullable = false, columnDefinition = "TEXT")
    private String markdown;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** For JPA only. */
    protected PostmortemEntity() {
    }

    /** A new row for a report that is not stored yet. */
    static PostmortemEntity from(Postmortem postmortem) {
        PostmortemEntity entity = new PostmortemEntity();
        entity.id = postmortem.id();
        entity.incidentId = postmortem.incidentId();
        entity.copyFrom(postmortem);
        return entity;
    }

    /** Copies what a regenerated report changes: the Markdown and when it was generated. */
    void copyFrom(Postmortem postmortem) {
        this.markdown = postmortem.markdown();
        this.generatedAt = postmortem.generatedAt();
    }

    /** Back to the domain record; its compact constructor re-checks every rule. */
    Postmortem toRecord() {
        return new Postmortem(id, incidentId, markdown, generatedAt);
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
