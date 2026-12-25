package io.aegisops.commander.demo;

import java.util.Optional;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import io.aegisops.shield.infra.EngineStats;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.AuthToken;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.service.api.UserView;
import java.util.Set;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.ChaosScenarioView;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ServerStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * DEMO ONLY, off by default ({@code aegis.demo.simulated-peers=true} to switch it on).
 *
 * <p>Simulated shield and telemetry facades, so the saga can be shown before their gRPC servers exist: every action
 * only writes "[SIMULATED shield|telemetry] ..." in the log after a short delay, and the live metrics are healthy
 * values.
 * <ul>
 *   <li>{@code aegis.demo.simulated-peers=true}: shield and telemetry simulated (offline demo).</li>
 *   <li>{@code + aegis.demo.simulated-telemetry=false}: only shield simulated; telemetry is the real one, over gRPC.</li>
 * </ul>
 * When the real gRPC clients of shield and telemetry are both in the app, this class goes away.
 */
@Configuration
@ConditionalOnProperty(name = "aegis.demo.simulated-peers", havingValue = "true")
class SimulatedPeers {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPeers.class);

    @Bean
    ShieldModule simulatedShield(@Value("${aegis.demo.simulated-latency-ms:700}") long latencyMs) {
        log.warn("DEMO MODE: shield is SIMULATED (aegis.demo.simulated-peers=true)");
        return new ShieldModule() {
            @Override
            public BlockedIp blockIp(String ip, String serverId, String reason, String incidentId, int ttlMinutes,
                                     String idempotencyKey) {
                pause(latencyMs);
                log.info("[SIMULATED shield] block {} on {} for {} min (key {})", ip, serverId, ttlMinutes, idempotencyKey);
                Instant now = Instant.now();
                return new BlockedIp(UUID.randomUUID(), ip, serverId, reason, BlockSource.AI, incidentId, now,
                        ttlMinutes == 0 ? null : now.plusSeconds(ttlMinutes * 60L));
            }

            @Override
            public void unblockIp(String ip, String incidentId, String idempotencyKey) {
                pause(latencyMs);
                log.info("[SIMULATED shield] unblock {} (key {})", ip, idempotencyKey);
            }

            @Override public IpReputation getIpReputation(String ip) { throw notInDemo(); }
            @Override public List<AnomalyRecord> listActiveAnomalies(String serverId) { throw notInDemo(); }
            @Override public AuthToken login(String username, String password) { throw notInDemo(); }
            @Override public List<ThresholdRule> listRules() { throw notInDemo(); }
            @Override public ThresholdRule getRule(UUID id) { throw notInDemo(); }
            @Override public ThresholdRule createRule(RuleRequest request, String actor) { throw notInDemo(); }
            @Override public ThresholdRule updateRule(UUID id, RuleRequest request, String actor) { throw notInDemo(); }
            @Override public void deleteRule(UUID id, String actor) { throw notInDemo(); }
            @Override public List<BlockedIp> listActiveBlocks() { throw notInDemo(); }
            @Override public BlockedIp blockIpManually(String ip, String serverId, String reason, int ttl, String actor) { throw notInDemo(); }
            @Override public void unblockIpManually(String ip, String actor) { throw notInDemo(); }
            @Override public List<AuditEntry> listAuditEntries(int limit) { throw notInDemo(); }
            @Override public PageResult<AnomalyRecord> listAnomalies(String serverId, Instant from, PageQuery page) { throw notInDemo(); }
            @Override public EngineStats getEngineStats() { throw notInDemo(); }
            @Override public AnomalyRecord recordAnomaly(CriticalAnomalyPayload event) { throw notInDemo(); }
            @Override public Optional<AnomalyRecord> resolveAnomaly(String anomalyId, Instant resolvedAt) { throw notInDemo(); }
            @Override public PageResult<AuditEntry> searchAuditEntries(String actor, String action, PageQuery page) { throw notInDemo(); }
            @Override public boolean recordChaos(ChaosEvent event) { throw notInDemo(); }
            @Override public List<UserView> listUsers() { throw notInDemo(); }
            @Override public UserView getUser(UUID id) { throw notInDemo(); }
            @Override public UserView createUser(String username, String password, Set<Role> roles, String actor) { throw notInDemo(); }
            @Override public UserView updateUser(UUID id, boolean enabled, Set<Role> roles, String actor) { throw notInDemo(); }
            @Override public void resetUserPassword(UUID id, String newPassword, String actor) { throw notInDemo(); }
        };
    }

    /**
     * Simulated telemetry, unless {@code aegis.demo.simulated-telemetry=false}: then the real TelemetryModule comes
     * from telemetry-service-grpc-cli (it backs off while this bean exists) and the saga talks to telemetry-app.
     */
    @Bean
    @ConditionalOnProperty(name = "aegis.demo.simulated-telemetry", havingValue = "true", matchIfMissing = true)
    TelemetryModule simulatedTelemetry(@Value("${aegis.demo.simulated-latency-ms:700}") long latencyMs) {
        log.warn("DEMO MODE: telemetry is SIMULATED (aegis.demo.simulated-peers=true)");
        return new TelemetryModule() {
            private ActionOutcome done(String what, String server) {
                pause(latencyMs);
                log.info("[SIMULATED telemetry] {} {}", what, server);
                return new ActionOutcome(true, what + " " + server + " (simulated)", UUID.randomUUID());
            }

            @Override public ActionOutcome isolateServer(RemediationCommand c) { return done("isolate", c.serverKey()); }
            @Override public ActionOutcome reintegrateServer(RemediationCommand c) { return done("reintegrate", c.serverKey()); }
            @Override public ActionOutcome restartServer(RemediationCommand c) { return done("restart", c.serverKey()); }
            @Override public ActionOutcome stopChaos(String serverKey) { return done("stop chaos on", serverKey); }

            /** Healthy values: the attack is over once the steps before VERIFY have run. */
            @Override
            public MetricSample getLiveMetrics(String serverKey) {
                int rps = ThreadLocalRandom.current().nextInt(150, 260);
                log.info("[SIMULATED telemetry] metrics of {}: {} req/s", serverKey, rps);
                return new MetricSample(serverKey, Instant.now(), 32, 41, 48, 0.001, rps, ServerStatus.UP);
            }

            @Override public List<ServerView> listServers() { throw notInDemo(); }
            @Override public ServerView getServer(String serverKey) { throw notInDemo(); }
            @Override public List<ChaosScenarioView> listChaosScenarios() { throw notInDemo(); }
            @Override public ChaosRunView startChaos(StartChaosCommand command) { throw notInDemo(); }
        };
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static UnsupportedOperationException notInDemo() {
        return new UnsupportedOperationException("Not simulated in the demo mode");
    }
}
