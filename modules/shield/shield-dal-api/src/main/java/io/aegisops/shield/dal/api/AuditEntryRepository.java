package io.aegisops.shield.dal.api;

import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.infra.AuditEntry;

import java.util.List;

/**
 * The regulatory audit trail (table audit_entry). Append-only: there is no update and no delete,
 * and the database itself refuses them (trigger in V2__users_blocklist_anomalies_audit.sql).
 * Implemented by shield-dal-jpa; written by every service method that changes something.
 */
public interface AuditEntryRepository {

    /** Adds one line. An entry whose id is already stored is refused (it is never overwritten). Returns what was saved. */
    AuditEntry append(AuditEntry entry);

    /**
     * The {@code limit} most recent lines, newest first.
     *
     * @param limit at least 1
     */
    List<AuditEntry> findLatest(int limit);

    /**
     * Audit lines, newest first ({@code GET /api/v1/audit?actor=&action=}).
     *
     * @param actor  only this actor (exact match); {@code null} = everyone
     * @param action only this action (exact match, e.g. {@code BLOCK_IP}); {@code null} = every action
     */
    PageResult<AuditEntry> search(String actor, String action, PageQuery page);
}
