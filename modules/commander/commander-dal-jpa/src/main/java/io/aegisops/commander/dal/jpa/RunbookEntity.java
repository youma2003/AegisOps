package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.Runbook;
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
 * JPA mapping of the {@code runbook} table (V3__runbook.sql). The code (RB-01...) never changes once stored;
 * the title and the content can be edited. Never leaves commander-dal-jpa.
 */
@Entity
@Table(name = "runbook")
class RunbookEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "code", nullable = false, updatable = false, length = 16)
    private String code;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** For JPA only. */
    protected RunbookEntity() {
    }

    /** A new row for a runbook that is not stored yet. */
    static RunbookEntity from(Runbook runbook) {
        RunbookEntity entity = new RunbookEntity();
        entity.id = runbook.id();
        entity.code = runbook.code();
        entity.copyFrom(runbook);
        return entity;
    }

    /** Copies what can be edited: the title and the content. */
    void copyFrom(Runbook runbook) {
        this.title = runbook.title();
        this.content = runbook.content();
    }

    /** Back to the domain record; its compact constructor re-checks every rule. */
    Runbook toRecord() {
        return new Runbook(id, code, title, content);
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
