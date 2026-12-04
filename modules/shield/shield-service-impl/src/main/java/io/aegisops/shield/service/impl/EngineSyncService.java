package io.aegisops.shield.service.impl;

import io.aegisops.shield.infra.EngineStats;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.shield.dal.api.ShieldEngineGateway;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.service.impl.crud.BlockedIpCrudService;
import io.aegisops.shield.service.impl.crud.ThresholdRuleCrudService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Keeps the Quarkus shield-engine in step with shield_db: after a change commits, sends it the whole rule set or the
 * whole blocklist (SyncRules / SyncBlocklist).
 * <p>
 * An engine that is down must not undo an admin's change: a failed push is logged, not thrown. Because every push
 * carries the full set, the next push (or {@link #resyncAll()} at startup) repairs it.
 */
@Service
public class EngineSyncService {

    private static final Logger log = LoggerFactory.getLogger(EngineSyncService.class);

    /** 503: shield works, but the Quarkus engine cannot be reached right now. */
    public static final ErrorType ENGINE_UNAVAILABLE =
            new ErrorType("engine-unavailable", "Detection engine unavailable", 503);

    private final ThresholdRuleCrudService rules;
    private final BlockedIpCrudService blocks;
    private final ShieldEngineGateway engine;
    private final Clock clock;
    /** Last version sent: versions only grow, even with two pushes in the same millisecond. */
    private final AtomicLong lastVersion = new AtomicLong();

    public EngineSyncService(ThresholdRuleCrudService rules, BlockedIpCrudService blocks, ShieldEngineGateway engine,
                             Clock clock) {
        this.rules = rules;
        this.blocks = blocks;
        this.engine = engine;
        this.clock = clock;
    }

    /** Pushes the rules once the current transaction commits. */
    public void rulesChanged() {
        AfterCommit.run(this::pushRules);
    }

    /** Pushes the blocklist once the current transaction commits. */
    public void blocklistChanged() {
        AfterCommit.run(this::pushBlocklist);
    }

    /** Pushes both now: for the app's startup and for a periodic safety net. */
    public void resyncAll() {
        pushRules();
        pushBlocklist();
    }

    /**
     * The engine's own counters, asked live.
     *
     * @throws AegisException {@link #ENGINE_UNAVAILABLE} (503) when the engine does not answer in time
     */
    public EngineStats stats() {
        try {
            return engine.stats();
        } catch (RuntimeException e) {
            log.warn("GetEngineStats failed: {}", e.toString());
            throw new AegisException(ENGINE_UNAVAILABLE, "shield-engine did not answer; try again shortly");
        }
    }

    void pushRules() {
        try {
            engine.syncRules(nextVersion(), rules.findEnabled());
        } catch (RuntimeException e) {
            log.warn("SyncRules to shield-engine failed, the next change or resync will retry: {}", e.toString());
        }
    }

    void pushBlocklist() {
        try {
            // Distinct and sorted: an IP blocked on two servers is one entry for the engine.
            List<String> ips = List.copyOf(new TreeSet<>(blocks.findActive(clock.instant()).stream()
                    .map(BlockedIp::ip).toList()));
            engine.syncBlocklist(nextVersion(), ips);
        } catch (RuntimeException e) {
            log.warn("SyncBlocklist to shield-engine failed, the next change or resync will retry: {}", e.toString());
        }
    }

    private long nextVersion() {
        long now = clock.millis();
        return lastVersion.updateAndGet(last -> Math.max(last + 1, now));
    }
}
