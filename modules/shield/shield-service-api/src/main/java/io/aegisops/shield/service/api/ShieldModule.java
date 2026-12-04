package io.aegisops.shield.service.api;

import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.ThresholdRule;

import java.util.List;
import java.util.UUID;

/**
 * The facade of shield: the only door into the module.
 * Other modules (commander's AI tools) and shield's own REST controllers call shield through this interface,
 * never through its services or database.
 * <p>
 * Every method that changes something writes one line to the audit trail.
 * {@code actor} is the username taken from the JWT; the AI methods use {@code AI_COMMANDER}.
 */
public interface ShieldModule {

    // ---- Used by the AI (mirrors ShieldService in proto/aegisops/v1/shield.proto) ----
    // Idempotency: each idempotencyKey is saved in table processed_request (key, operation, result, created_at).
    // A key seen before = the stored result is returned and nothing is done twice (no second block, audit line or event).

    /**
     * Blocks an IP on a server, at the AI's request.
     *
     * @param ttlMinutes     how long the block lasts; 0 = permanent
     * @param idempotencyKey same key sent twice = the IP is blocked only once
     * @return the saved block
     */
    BlockedIp blockIp(String ip, String serverId, String reason, String incidentId,
                      int ttlMinutes, String idempotencyKey);

    /** Removes an IP from the blocklist. */
    void unblockIp(String ip, String incidentId, String idempotencyKey);

    /** Is this IP blocked, and how many anomalies did it cause in the last 24 hours? */
    IpReputation getIpReputation(String ip);

    /** The anomalies currently open on a server. */
    List<AnomalyRecord> listActiveAnomalies(String serverId);

    // ---- Login ----

    /**
     * Checks the password and issues a JWT.
     * Wrong username or password: throws an error, without saying which of the two was wrong.
     */
    AuthToken login(String username, String password);

    // ---- Detection rules (ADMIN edits, everyone reads). Every change is pushed to shield-engine ----

    List<ThresholdRule> listRules();

    ThresholdRule getRule(UUID id);

    ThresholdRule createRule(RuleRequest request, String actor);

    ThresholdRule updateRule(UUID id, RuleRequest request, String actor);

    void deleteRule(UUID id, String actor);

    // ---- Blocklist, from the dashboard ----

    /** The blocks that have not expired yet. */
    List<BlockedIp> listActiveBlocks();

    /**
     * Blocks an IP by hand (source MANUAL, no incident).
     *
     * @param serverId   the server to protect, or {@code null} for every server
     * @param ttlMinutes 0 = permanent
     */
    BlockedIp blockIpManually(String ip, String serverId, String reason, int ttlMinutes, String actor);

    void unblockIpManually(String ip, String actor);

    // ---- Audit trail (read only: nobody can edit or delete it) ----

    /** The most recent audit lines, newest first. */
    List<AuditEntry> listAuditEntries(int limit);
}
