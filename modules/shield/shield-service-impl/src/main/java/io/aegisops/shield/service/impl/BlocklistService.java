package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.IpAddresses;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.shield.dal.api.FirewallEventPublisher;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.ProcessedRequest;
import io.aegisops.shield.infra.event.FirewallPayload;
import io.aegisops.shield.service.impl.crud.AnomalyRecordCrudService;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import io.aegisops.shield.service.impl.crud.BlockedIpCrudService;
import io.aegisops.shield.service.impl.crud.ProcessedRequestCrudService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The blocklist, for the AI (gRPC, idempotent) and for the dashboard (manual).
 * <p>
 * Every change, in one transaction: the blocked_ip rows, one audit line and, for the AI, the processed_request row.
 * Only after the commit: one Kafka event per block (aegis.firewall.commands) and the new blocklist pushed to the engine.
 */
@Service
public class BlocklistService {

    static final String OP_BLOCK = "BLOCK_IP";
    static final String OP_UNBLOCK = "UNBLOCK_IP";
    static final Duration REPUTATION_WINDOW = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(BlocklistService.class);

    private final BlockedIpCrudService blocks;
    private final AnomalyRecordCrudService anomalies;
    private final ProcessedRequestCrudService processed;
    private final AuditEntryCrudService audit;
    private final EngineSyncService engine;
    private final FirewallEventPublisher events;
    private final Clock clock;

    public BlocklistService(BlockedIpCrudService blocks, AnomalyRecordCrudService anomalies,
                            ProcessedRequestCrudService processed, AuditEntryCrudService audit,
                            EngineSyncService engine, FirewallEventPublisher events, Clock clock) {
        this.blocks = blocks;
        this.anomalies = anomalies;
        this.processed = processed;
        this.audit = audit;
        this.engine = engine;
        this.events = events;
        this.clock = clock;
    }

    // ---- AI (idempotent) ----

    /**
     * Blocks an IP for the AI. The same idempotencyKey again returns the first result and does nothing else.
     *
     * @throws ConflictException if the key was used for another operation, or its block was removed since
     */
    @Transactional
    public BlockedIp blockByAi(String ip, String serverId, String reason, String incidentId, int ttlMinutes,
                               String idempotencyKey) {
        Checks.notBlank(idempotencyKey, "idempotencyKey");
        Optional<ProcessedRequest> seen = processed.findByKey(idempotencyKey);
        if (seen.isPresent()) {
            ProcessedRequest first = requireOperation(seen.get(), OP_BLOCK);
            return blocks.findById(first.resultId()).orElseThrow(() -> new ConflictException(
                    "idempotencyKey " + idempotencyKey + " was already processed; its block has been removed since"));
        }
        BlockedIp block = block(ip, serverId, reason, BlockSource.AI, incidentId, ttlMinutes, AuditActions.AI_COMMANDER);
        // In the same transaction: two calls racing with the same key cannot both commit (unique key).
        processed.save(ProcessedRequest.of(idempotencyKey, OP_BLOCK, block.id(), clock.instant()));
        return block;
    }

    /**
     * Unblocks an IP (on every server) for the AI. The same idempotencyKey again does nothing.
     *
     * @throws NotFoundException if the IP is not blocked (first call only)
     */
    @Transactional
    public void unblockByAi(String ip, String incidentId, String idempotencyKey) {
        Checks.notBlank(idempotencyKey, "idempotencyKey");
        Optional<ProcessedRequest> seen = processed.findByKey(idempotencyKey);
        if (seen.isPresent()) {
            requireOperation(seen.get(), OP_UNBLOCK);
            return;
        }
        unblock(ip, incidentId, AuditActions.AI_COMMANDER);
        processed.save(ProcessedRequest.of(idempotencyKey, OP_UNBLOCK, null, clock.instant()));
    }

    /** Is the IP blocked right now, and in how many anomalies of the last 24 hours was it a suspect? */
    @Transactional(readOnly = true)
    public IpReputation reputation(String ip) {
        requireIp(ip);
        Instant now = clock.instant();
        boolean blocked = !blocks.findActiveByIp(ip, now).isEmpty();
        return new IpReputation(ip, blocked, anomalies.countBySuspectIpSince(ip, now.minus(REPUTATION_WINDOW)));
    }

    // ---- Dashboard ----

    @Transactional
    public BlockedIp blockManually(String ip, String serverId, String reason, int ttlMinutes, String actor) {
        return block(ip, serverId, reason, BlockSource.MANUAL, null, ttlMinutes, actor);
    }

    /** @throws NotFoundException if the IP is not blocked */
    @Transactional
    public void unblockManually(String ip, String actor) {
        unblock(ip, null, actor);
    }

    @Transactional(readOnly = true)
    public List<BlockedIp> listActive() {
        return blocks.findActive(clock.instant());
    }

    /**
     * Deletes the blocks whose time is up. Meant to run on a schedule (the app decides how often).
     * Like an unblock: one audit line (actor SYSTEM), then, after the commit, one IpUnblockedEvent per block so the
     * firewall lifts it too, and the new blocklist pushed to the engine. No event when a newer block still covers
     * the same target (blocked again before this ran): the firewall must keep it.
     *
     * @return how many were deleted
     */
    @Transactional
    public int purgeExpired() {
        Instant now = clock.instant();
        List<BlockedIp> expired = blocks.findExpired(now);
        if (expired.isEmpty()) {
            return 0;
        }
        expired.forEach(b -> blocks.delete(b.id()));
        audit.record(AuditActions.SYSTEM, AuditActions.BLOCKS_EXPIRED, null, AuditDetails.with("count", expired.size())
                .and("ips", String.join(",", expired.stream().map(BlockedIp::ip).distinct().toList()))
                .json());

        List<BlockedIp> active = blocks.findActive(now);
        List<BlockedIp> lifted = expired.stream()
                .filter(e -> active.stream().noneMatch(a -> covers(a, e)))
                .toList();
        String traceId = traceId();
        AfterCommit.run(() -> lifted.forEach(
                b -> publish(() -> events.ipUnblocked(FirewallPayload.of(b), traceId), b)));
        engine.blocklistChanged();
        return expired.size();
    }

    // ---- shared ----

    /**
     * Saves a new block. If the same IP is already actively blocked on the same server (or on every server),
     * that block is returned instead: no duplicate row, no second event.
     */
    private BlockedIp block(String ip, String serverId, String reason, BlockSource source, String incidentId,
                            int ttlMinutes, String actor) {
        requireIp(ip);
        Instant now = clock.instant();
        String server = blankToNull(serverId);
        Optional<BlockedIp> already = blocks.findActiveByIp(ip, now).stream()
                .filter(b -> Objects.equals(b.serverId(), server))
                .findFirst();
        if (already.isPresent()) {
            return already.get();
        }

        // BlockedIp.of checks the rest: reason, ttl >= 0, an AI block needs its incidentId.
        BlockedIp saved = blocks.save(BlockedIp.of(ip, server, reason, source, blankToNull(incidentId), now, ttlMinutes));
        audit.record(actor, AuditActions.BLOCK_IP, ip, AuditDetails.with("serverId", saved.serverId())
                .and("reason", saved.reason())
                .and("source", saved.source().name())
                .and("incidentId", saved.incidentId())
                .and("expiresAt", saved.expiresAt())
                .json());

        String traceId = traceId();
        AfterCommit.run(() -> publish(() -> events.ipBlocked(FirewallPayload.of(saved), traceId), saved));
        engine.blocklistChanged();
        return saved;
    }

    /** Does {@code active} still block the IP wherever {@code expired} did? (no serverId = every server) */
    private static boolean covers(BlockedIp active, BlockedIp expired) {
        return active.ip().equals(expired.ip())
                && (active.serverId() == null || active.serverId().equals(expired.serverId()));
    }

    /** Removes every active block of the IP (all servers). */
    private void unblock(String ip, String incidentId, String actor) {
        requireIp(ip);
        List<BlockedIp> active = blocks.findActiveByIp(ip, clock.instant());
        if (active.isEmpty()) {
            throw new NotFoundException("Blocked IP", ip);
        }
        active.forEach(b -> blocks.delete(b.id()));
        audit.record(actor, AuditActions.UNBLOCK_IP, ip, AuditDetails.with("incidentId", blankToNull(incidentId))
                .and("blocksRemoved", active.size())
                .json());

        String traceId = traceId();
        AfterCommit.run(() -> active.forEach(
                b -> publish(() -> events.ipUnblocked(FirewallPayload.of(b), traceId), b)));
        engine.blocklistChanged();
    }

    /** The database change is committed: a Kafka failure is logged, the engine sync still carries the blocklist. */
    private static void publish(Runnable send, BlockedIp block) {
        try {
            send.run();
        } catch (RuntimeException e) {
            log.warn("Could not publish the firewall event for {} (block {}): {}", block.ip(), block.id(), e.toString());
        }
    }

    private static ProcessedRequest requireOperation(ProcessedRequest seen, String operation) {
        if (!seen.operation().equals(operation)) {
            throw new ConflictException("idempotencyKey " + seen.idempotencyKey() + " was already used for "
                    + seen.operation());
        }
        return seen;
    }

    private static void requireIp(String ip) {
        Checks.isTrue(IpAddresses.isValid(ip), "not a valid IP address: " + ip);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    /** Taken now, on the request's thread: after-commit code may run where the MDC is gone. */
    private static String traceId() {
        return TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY));
    }
}
