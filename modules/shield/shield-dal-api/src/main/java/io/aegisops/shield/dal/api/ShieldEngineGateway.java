package io.aegisops.shield.dal.api;

import io.aegisops.shield.infra.EngineStats;
import io.aegisops.shield.infra.ThresholdRule;

import java.util.Collection;
import java.util.List;

/**
 * The Quarkus shield-engine, seen from shield (ShieldEngineService in proto/aegisops/v1/shield_engine.proto).
 * Implemented by shield-dal-grpc. Each call sends the <em>whole</em> current set, so a call that was missed is
 * repaired by the next one.
 */
public interface ShieldEngineGateway {

    /**
     * SyncRules: replaces the engine's rules.
     *
     * @param version grows with every change, so the engine can ignore an older set arriving late
     * @param rules   the enabled rules only
     */
    void syncRules(long version, List<ThresholdRule> rules);

    /**
     * SyncBlocklist: replaces the engine's blocklist.
     *
     * @param version grows with every change
     * @param ips     every IP blocked right now, each once
     */
    void syncBlocklist(long version, Collection<String> ips);

    /** GetEngineStats: the engine's own counters. Fails (does not return null) when the engine cannot answer. */
    EngineStats stats();
}
