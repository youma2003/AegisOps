package io.aegisops.shield.infra.event;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.IpAddresses;
import io.aegisops.shield.infra.BlockedIp;

import java.time.Instant;

/**
 * Payload of IpBlockedEvent and IpUnblockedEvent on aegis.firewall.commands
 * (events/schemas/firewall-command.schema.json). Produced by shield, read by the probe and the engine.
 *
 * @param blockedBy {@code AI_COMMANDER} or {@code ADMIN}
 * @param expiresAt {@code null} = permanent
 */
public record FirewallPayload(
        String ip,
        String serverId,
        String reason,
        String incidentId,
        String blockedBy,
        Instant expiresAt) {

    public FirewallPayload {
        Checks.isTrue(IpAddresses.isValid(ip), "not a valid IP address: " + ip);
        Checks.notBlank(reason, "reason");
        Checks.isTrue(blockedBy == null || blockedBy.equals("AI_COMMANDER") || blockedBy.equals("ADMIN"),
                "blockedBy must be AI_COMMANDER or ADMIN");
    }

    public static FirewallPayload of(BlockedIp block, String serverId) {
        return new FirewallPayload(block.ip(), serverId, block.reason(), block.incidentId(),
                block.source().blockedBy(), block.expiresAt());
    }
}
