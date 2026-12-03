package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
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
 * JPA mapping of table {@code server} (see V1__init.sql). Never leaves this module:
 * callers only see the domain {@link Server}.
 */
@Entity
@Table(name = "server")
class ServerEntity {

    @Id
    private UUID id;

    private String serverKey;
    private String name;
    private String zone;

    @Enumerated(EnumType.STRING)
    private ServerStatus status;

    private double baselineCpu;
    private double baselineMem;

    private Instant createdAt;
    private Instant updatedAt;

    @Version
    private Long version;

    /** Required by JPA; not for our code. */
    protected ServerEntity() {
    }

    /** New entity from a domain server (not yet stored: version stays null). */
    static ServerEntity from(Server server) {
        ServerEntity entity = new ServerEntity();
        entity.id = server.id();
        entity.copyFrom(server);
        return entity;
    }

    /** Overwrites the business fields; keeps id, createdAt and version. */
    void copyFrom(Server server) {
        this.serverKey = server.serverKey();
        this.name = server.name();
        this.zone = server.zone();
        this.status = server.status();
        this.baselineCpu = server.baselineCpu();
        this.baselineMem = server.baselineMem();
    }

    Server toDomain() {
        return new Server(id, serverKey, name, zone, status, baselineCpu, baselineMem);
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