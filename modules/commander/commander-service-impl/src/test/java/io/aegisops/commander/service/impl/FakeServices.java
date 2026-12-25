package io.aegisops.commander.service.impl;

import java.util.Optional;
import java.time.Instant;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import io.aegisops.shield.infra.EngineStats;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.AuthToken;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.service.api.UserView;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.MetricSample;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * In-memory fakes of the other modules' facades (shield, telemetry): they record every call and can be told to fail.
 * The saga is tested against them; in the app, the real ones come from the gRPC clients.
 */
final class FakeServices {

    private FakeServices() {
    }

    /** Every call received, in order, e.g. "BLOCK_IP 203.0.113.7 key=...". */
    static final class Calls {
        final List<String> log = new ArrayList<>();
    }

    static final class FakeShield implements ShieldModule {
        final Calls calls;
        final Set<String> failingIps = new HashSet<>();
        int lastTtlMinutes;
        String lastIncidentId;
        String lastServerId;

        FakeShield(Calls calls) {
            this.calls = calls;
        }

        @Override
        public BlockedIp blockIp(String ip, String serverId, String reason, String incidentId, int ttlMinutes,
                                 String idempotencyKey) {
            calls.log.add("BLOCK_IP " + ip + " key=" + idempotencyKey);
            lastTtlMinutes = ttlMinutes;
            lastIncidentId = incidentId;
            lastServerId = serverId;
            if (failingIps.contains(ip)) {
                throw new IllegalStateException("shield unavailable");
            }
            return null;   // the saga does not read it
        }

        final Set<String> failingUnblocks = new HashSet<>();

        @Override
        public void unblockIp(String ip, String incidentId, String idempotencyKey) {
            calls.log.add("UNBLOCK_IP " + ip + " key=" + idempotencyKey);
            if (failingUnblocks.contains(ip)) {
                throw new IllegalStateException("shield unavailable");
            }
        }

        @Override public IpReputation getIpReputation(String ip) { throw new UnsupportedOperationException(); }
        @Override public List<AnomalyRecord> listActiveAnomalies(String serverId) { throw new UnsupportedOperationException(); }
        @Override public AuthToken login(String username, String password) { throw new UnsupportedOperationException(); }
        @Override public List<ThresholdRule> listRules() { throw new UnsupportedOperationException(); }
        @Override public ThresholdRule getRule(UUID id) { throw new UnsupportedOperationException(); }
        @Override public ThresholdRule createRule(RuleRequest request, String actor) { throw new UnsupportedOperationException(); }
        @Override public ThresholdRule updateRule(UUID id, RuleRequest request, String actor) { throw new UnsupportedOperationException(); }
        @Override public void deleteRule(UUID id, String actor) { throw new UnsupportedOperationException(); }
        @Override public List<BlockedIp> listActiveBlocks() { throw new UnsupportedOperationException(); }
        @Override public BlockedIp blockIpManually(String ip, String serverId, String reason, int ttl, String actor) { throw new UnsupportedOperationException(); }
        @Override public void unblockIpManually(String ip, String actor) { throw new UnsupportedOperationException(); }
        @Override public List<AuditEntry> listAuditEntries(int limit) { throw new UnsupportedOperationException(); }
        @Override public PageResult<AnomalyRecord> listAnomalies(String serverId, Instant from, PageQuery page) { throw new UnsupportedOperationException(); }
        @Override public EngineStats getEngineStats() { throw new UnsupportedOperationException(); }
        @Override public AnomalyRecord recordAnomaly(CriticalAnomalyPayload event) { throw new UnsupportedOperationException(); }
        @Override public Optional<AnomalyRecord> resolveAnomaly(String anomalyId, Instant resolvedAt) { throw new UnsupportedOperationException(); }
        @Override public PageResult<AuditEntry> searchAuditEntries(String actor, String action, PageQuery page) { throw new UnsupportedOperationException(); }
        @Override public boolean recordChaos(ChaosEvent event) { throw new UnsupportedOperationException(); }
        @Override public List<UserView> listUsers() { throw new UnsupportedOperationException(); }
        @Override public UserView getUser(UUID id) { throw new UnsupportedOperationException(); }
        @Override public UserView createUser(String username, String password, Set<Role> roles, String actor) { throw new UnsupportedOperationException(); }
        @Override public UserView updateUser(UUID id, boolean enabled, Set<Role> roles, String actor) { throw new UnsupportedOperationException(); }
        @Override public void resetUserPassword(UUID id, String newPassword, String actor) { throw new UnsupportedOperationException(); }
    }

    static final class FakeTelemetry implements TelemetryModule {
        final Calls calls;
        final Set<String> failingActions = new HashSet<>();     // e.g. "RESTART"
        RemediationCommand lastCommand;
        /** What getLiveMetrics returns for a server (set by the verification tests). */
        Function<String, MetricSample> metrics = server -> { throw new UnsupportedOperationException(); };

        FakeTelemetry(Calls calls) {
            this.calls = calls;
        }

        private ActionOutcome outcome(String action, String server, String key) {
            calls.log.add(action + " " + server + (key == null ? "" : " key=" + key));
            boolean ok = !failingActions.contains(action);
            return new ActionOutcome(ok, ok ? action + " done" : action + " failed on " + server, UUID.randomUUID());
        }

        @Override public ActionOutcome isolateServer(RemediationCommand c) { lastCommand = c; return outcome("ISOLATE", c.serverKey(), c.idempotencyKey()); }
        @Override public ActionOutcome reintegrateServer(RemediationCommand c) { lastCommand = c; return outcome("REINTEGRATE", c.serverKey(), c.idempotencyKey()); }
        @Override public ActionOutcome restartServer(RemediationCommand c) { lastCommand = c; return outcome("RESTART", c.serverKey(), c.idempotencyKey()); }
        @Override public ActionOutcome stopChaos(String serverKey) { return outcome("STOP_CHAOS", serverKey, null); }
        @Override public MetricSample getLiveMetrics(String serverKey) {
            calls.log.add("METRICS " + serverKey);
            return metrics.apply(serverKey);
        }

        @Override public List<ServerView> listServers() { throw new UnsupportedOperationException(); }
        @Override public ServerView getServer(String serverKey) { throw new UnsupportedOperationException(); }
        @Override public List<ChaosScenarioView> listChaosScenarios() { throw new UnsupportedOperationException(); }
        @Override public ChaosRunView startChaos(StartChaosCommand command) { throw new UnsupportedOperationException(); }
    }
}
