package io.aegisops.shield.infra;

import io.aegisops.core.infra.Checks;

import java.time.Instant;
import java.util.UUID;

/**
 * One line of the regulatory audit trail (table audit_entry, append-only: never updated or deleted).
 *
 * @param actor       username, or {@code AI_COMMANDER}
 * @param action      e.g. {@code BLOCK_IP}, {@code RULE_UPDATED}, {@code LOGIN}
 * @param target      what was acted on, e.g. an IP or a rule id
 * @param detailsJson extra details as a JSON object (column details jsonb), or {@code null}
 */
public record AuditEntry(
        UUID id,
        String actor,
        String action,
        String target,
        String detailsJson,
        String traceId,
        Instant at) {

    public AuditEntry {
        Checks.notNull(id, "id");
        Checks.notBlank(actor, "actor");
        Checks.notBlank(action, "action");
        Checks.isTrue(detailsJson == null || detailsJson.strip().startsWith("{"), "detailsJson must be a JSON object");
        Checks.notNull(at, "at");
    }
}
