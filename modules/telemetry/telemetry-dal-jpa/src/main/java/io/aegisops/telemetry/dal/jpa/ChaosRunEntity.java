package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ChaosRun;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping of table {@code chaos_run} (see V4__chaos_run.sql). Never leaves this module:
 * callers only see the domain {@link ChaosRun}.
 */
@Entity
@Table(name = "chaos_run")
class ChaosRunEntity {

    @Id
    private UUID id;

    private UUID scenarioId;
    private String chaosId;

    @Enumerated(EnumType.STRING)
    private ChaosRunStatus status;

    private String startedBy;
    private Instant startedAt;
    private Instant stoppedAt;

    @Version
    private Long version;

    /** Required by JPA; not for our code. */
    protected ChaosRunEntity() {
    }

    /** New entity from a domain run (not yet stored: version stays null). */
    static ChaosRunEntity from(ChaosRun run) {
        ChaosRunEntity entity = new ChaosRunEntity();
        entity.id = run.id();
        entity.copyFrom(run);
        return entity;
    }

    /** Overwrites the business fields; keeps id and version. */
    void copyFrom(ChaosRun run) {
        this.scenarioId = run.scenarioId();
        this.chaosId = run.chaosId();
        this.status = run.status();
        this.startedBy = run.startedBy();
        this.startedAt = run.startedAt();
        this.stoppedAt = run.stoppedAt();
    }

    ChaosRun toDomain() {
        return new ChaosRun(id, scenarioId, chaosId, status, startedBy, startedAt, stoppedAt);
    }
}