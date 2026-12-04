package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.impl.crud.ThresholdRuleCrudService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The rules, read from memory: the dashboard reads them far more often than an admin changes them.
 * <ul>
 *   <li>a change on this replica empties the cache right away, and again after its commit;</li>
 *   <li>a change made on another replica is seen at the latest after {@code aegisops.shield.rules.cache-ttl}
 *       (30 s by default), since every copy expires;</li>
 *   <li>a read that raced with a change is never kept (generation check), so the cache cannot hold
 *       rules older than the last change it was told about.</li>
 * </ul>
 */
@Service
public class RuleCache {

    private record Snapshot(long generation, Instant loadedAt, List<ThresholdRule> rules) {
    }

    private final ThresholdRuleCrudService rules;
    private final Clock clock;
    private final Duration ttl;
    private final AtomicLong generation = new AtomicLong();
    private volatile Snapshot snapshot;

    public RuleCache(ThresholdRuleCrudService rules, Clock clock,
                     @Value("${aegisops.shield.rules.cache-ttl:30s}") Duration ttl) {
        this.rules = rules;
        this.clock = clock;
        this.ttl = ttl;
    }

    /** Every rule, enabled or not. */
    public List<ThresholdRule> all() {
        Instant now = clock.instant();
        Snapshot current = snapshot;
        long gen = generation.get();
        if (current != null && current.generation() == gen && now.isBefore(current.loadedAt().plus(ttl))) {
            return current.rules();
        }
        List<ThresholdRule> fresh = List.copyOf(rules.findAll());
        if (generation.get() == gen) {
            snapshot = new Snapshot(gen, now, fresh);
        }
        return fresh;
    }

    /** @throws NotFoundException if there is no such rule */
    public ThresholdRule get(UUID id) {
        return all().stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> new NotFoundException("Rule", id));
    }

    /** Forgets the cached rules: now, and once more when the current transaction commits. */
    public void invalidate() {
        generation.incrementAndGet();
        AfterCommit.run(generation::incrementAndGet);
    }
}
