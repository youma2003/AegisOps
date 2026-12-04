package io.aegisops.shield.infra;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.IpAddresses;

import java.time.Instant;
import java.util.UUID;

/**
 * An IP on the blocklist (table blocked_ip).
 *
 * @param serverId   the server to protect, or {@code null} for every server
 * @param incidentId the commander incident that asked for it, or {@code null} for a manual block
 * @param expiresAt  {@code null} means permanent
 */
public record BlockedIp(
        UUID id,
        String ip,
        String serverId,
        String reason,
        BlockSource source,
        String incidentId,
        Instant blockedAt,
        Instant expiresAt) {

    public BlockedIp {
        Checks.notNull(id, "id");
        Checks.isTrue(IpAddresses.isValid(ip), "not a valid IP address: " + ip);
        Checks.notBlank(reason, "reason");
        Checks.notNull(source, "source");
        Checks.notNull(blockedAt, "blockedAt");
        Checks.isTrue(expiresAt == null || expiresAt.isAfter(blockedAt), "expiresAt must be after blockedAt");
        Checks.isTrue(source != BlockSource.AI || (incidentId != null && !incidentId.isBlank()),
                "an AI block needs the incidentId");
    }

    /**
     * Builds a new block (from a gRPC BlockIp request or a manual block).
     *
     * @param ttlMinutes 0 = permanent
     */
    public static BlockedIp of(String ip, String serverId, String reason, BlockSource source, String incidentId,
                               Instant now, int ttlMinutes) {
        Checks.notNegative(ttlMinutes, "ttlMinutes");
        Instant expires = ttlMinutes == 0 ? null : now.plusSeconds(ttlMinutes * 60L);
        return new BlockedIp(UUID.randomUUID(), ip, serverId, reason, source, incidentId, now, expires);
    }

    public boolean isPermanent() {
        return expiresAt == null;
    }

    public boolean isActive(Instant now) {
        return expiresAt == null || now.isBefore(expiresAt);
    }
}
