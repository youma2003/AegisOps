package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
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
 * One row of table blocked_ip (V2__users_blocklist_anomalies_audit.sql).
 * Never leaves shield-dal-jpa: the rest of shield only sees the {@link BlockedIp} record.
 */
@Entity
@Table(name = "blocked_ip")
public class BlockedIpEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 45)
    private String ip;

    @Column(name = "server_id", length = 64)
    private String serverId;

    @Column(nullable = false, length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private BlockSource source;

    @Column(name = "incident_id", length = 64)
    private String incidentId;

    @Column(name = "blocked_at", nullable = false)
    private Instant blockedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    /** Required by JPA. */
    protected BlockedIpEntity() {
    }

    /** A new row for a block that is not in the database yet. */
    static BlockedIpEntity newFrom(BlockedIp block) {
        BlockedIpEntity e = new BlockedIpEntity();
        e.id = block.id();
        e.copyFrom(block);
        return e;
    }

    /** Copies the editable fields; id, timestamps and version are managed by JPA. */
    void copyFrom(BlockedIp block) {
        this.ip = block.ip();
        this.serverId = block.serverId();
        this.reason = block.reason();
        this.source = block.source();
        this.incidentId = block.incidentId();
        this.blockedAt = block.blockedAt();
        this.expiresAt = block.expiresAt();
    }

    /** Back to the record; its constructor re-checks every rule. */
    BlockedIp toRecord() {
        return new BlockedIp(id, ip, serverId, reason, source, incidentId, blockedAt, expiresAt);
    }
}
