package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.ChaosType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * JPA mapping of table {@code chaos_scenario} (see V3__chaos_scenario.sql). Never leaves this module:
 * callers only see the domain {@link ChaosScenario}.
 */
@Entity
@Table(name = "chaos_scenario")
class ChaosScenarioEntity {

    @Id
    private UUID id;

    private String name;

    @Enumerated(EnumType.STRING)
    private ChaosType type;

    private double intensity;
    @Column(name = "duration_s")
    private int durationS;
    private UUID targetServerId;

    /** Stored as one PostgreSQL TEXT[] column, not as a separate table. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> attackerIps;

    private Instant createdAt;
    private Instant updatedAt;

    @Version
    private Long version;

    /** Required by JPA; not for our code. */
    protected ChaosScenarioEntity() {
    }

    /** New entity from a domain scenario (not yet stored: version stays null). */
    static ChaosScenarioEntity from(ChaosScenario scenario) {
        ChaosScenarioEntity entity = new ChaosScenarioEntity();
        entity.id = scenario.id();
        entity.copyFrom(scenario);
        return entity;
    }

    /** Overwrites the business fields; keeps id, createdAt and version. */
    void copyFrom(ChaosScenario scenario) {
        this.name = scenario.name();
        this.type = scenario.type();
        this.intensity = scenario.intensity();
        this.durationS = scenario.durationS();
        this.targetServerId = scenario.targetServerId();
        this.attackerIps = new ArrayList<>(scenario.attackerIps());
    }

    ChaosScenario toDomain() {
        return new ChaosScenario(id, name, type, intensity, durationS, targetServerId, attackerIps);
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}