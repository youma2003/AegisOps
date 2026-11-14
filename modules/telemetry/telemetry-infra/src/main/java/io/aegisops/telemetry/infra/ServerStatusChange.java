package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.UUID;

/**
 * One line of a server's status history (table server_status_history).
 *
 * @param cause      why it changed, e.g. "isolated by commander" or "chaos CRASH"
 * @param incidentId the commander incident behind the change, or {@code null}
 */
public record ServerStatusChange(
        UUID id,
        UUID serverId,
        ServerStatus oldStatus,
        ServerStatus newStatus,
        String cause,
        String incidentId,
        Instant changedAt) {

    public ServerStatusChange {
        Checks.notNull(id, "id");
        Checks.notNull(serverId, "serverId");
        Checks.notNull(oldStatus, "oldStatus");
        Checks.notNull(newStatus, "newStatus");
        Checks.isTrue(oldStatus != newStatus, "a status change needs two different statuses");
        Checks.notBlank(cause, "cause");
        Checks.notNull(changedAt, "changedAt");
    }
}
