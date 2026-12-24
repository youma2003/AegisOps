package io.aegisops.shield.service.api;

import io.aegisops.shield.infra.EngineStats;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    // ---- Dashboard history and engine status (REST GET /api/v1/anomalies, /engine/stats) ----

    /**
     * Anomaly history, open and closed, newest first.
     *
     * @param serverId only this server; {@code null} or blank = every server
     * @param from     only anomalies detected at or after this time; {@code null} = from the beginning
     */
    PageResult<AnomalyRecord> listAnomalies(String serverId, Instant from, PageQuery page);

    /**
     * The Quarkus engine's live counters (GetEngineStats).
     * Throws a 503 {@code engine-unavailable} error when the engine does not answer.
     */
    EngineStats getEngineStats();

    // ---- Anomaly history, fed by Kafka (called by shield-ws-kafka listeners) ----
    // Both are idempotent: Kafka may deliver the same event twice.

    /**
     * Saves an anomaly read from aegis.alerts.critical (CriticalAnomalyDetectedEvent), with its suspect IPs.
     * An anomalyId already saved is returned as it is: no second record, no second audit line.
     *
     * @return the saved (or already saved) record
     */
    AnomalyRecord recordAnomaly(CriticalAnomalyPayload event);

    /**
     * Closes an anomaly when aegis.remediation.completed (AutoRemediationCompletedEvent) reports it as fixed
     * (the listener calls this for status RESOLVED).
     *
     * @param resolvedAt when the remediation finished
     * @return the closed record; empty if the anomaly is unknown or was already closed (nothing is done then)
     */
    Optional<AnomalyRecord> resolveAnomaly(String anomalyId, Instant resolvedAt);

    /**
     * Writes a chaos experiment (aegis.chaos.lifecycle) into the audit trail. Idempotent on the eventId.
     *
     * @return {@code false} if this event was already recorded
     */
    boolean recordChaos(ChaosEvent event);

    // ---- Login ----

    /**
     * Checks the password and issues a JWT.
     * Wrong username or password: throws an error, without saying which of the two was wrong.
     */
    AuthToken login(String username, String password);

    // ---- Users (ADMIN only). No delete: an account is disabled, so the audit trail still points to a real user ----

    List<UserView> listUsers();

    UserView getUser(UUID id);

    /**
     * Creates an enabled account.
     *
     * @param password 12 characters or more
     * @param roles    at least one
     */
    UserView createUser(String username, String password, Set<Role> roles, String actor);

    /** Replaces the roles and the enabled flag. Refused (409) if it would leave no enabled ADMIN. */
    UserView updateUser(UUID id, boolean enabled, Set<Role> roles, String actor);

    void resetUserPassword(UUID id, String newPassword, String actor);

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

    /**
     * Audit lines, newest first, one page at a time.
     *
     * @param actor  only this actor (exact username, or AI_COMMANDER / SYSTEM); {@code null} or blank = everyone
     * @param action only this action (e.g. BLOCK_IP); {@code null} or blank = every action
     */
    PageResult<AuditEntry> searchAuditEntries(String actor, String action, PageQuery page);
}
