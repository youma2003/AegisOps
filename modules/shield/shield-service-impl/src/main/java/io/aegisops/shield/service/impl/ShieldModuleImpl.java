package io.aegisops.shield.service.impl;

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
import io.aegisops.shield.service.api.AuthToken;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.service.api.UserView;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The facade of shield, local implementation: no logic here, each method hands over to one business service.
 * shield's REST/gRPC controllers and (in the monolith) commander call this; remote callers use shield-service-grpc-cli.
 */
@Service
public class ShieldModuleImpl implements ShieldModule {

    private final BlocklistService blocklist;
    private final AnomalyService anomalies;
    private final RuleService rules;
    private final AuthService auth;
    private final AuditEntryCrudService audit;
    private final EngineSyncService engine;
    private final UserService users;
    private final ChaosAuditService chaos;

    public ShieldModuleImpl(BlocklistService blocklist, AnomalyService anomalies, RuleService rules, AuthService auth,
                            AuditEntryCrudService audit, EngineSyncService engine, UserService users,
                            ChaosAuditService chaos) {
        this.users = users;
        this.chaos = chaos;
        this.engine = engine;
        this.blocklist = blocklist;
        this.anomalies = anomalies;
        this.rules = rules;
        this.auth = auth;
        this.audit = audit;
    }

    // ---- AI ----

    @Override
    public BlockedIp blockIp(String ip, String serverId, String reason, String incidentId, int ttlMinutes,
                             String idempotencyKey) {
        return blocklist.blockByAi(ip, serverId, reason, incidentId, ttlMinutes, idempotencyKey);
    }

    @Override
    public void unblockIp(String ip, String incidentId, String idempotencyKey) {
        blocklist.unblockByAi(ip, incidentId, idempotencyKey);
    }

    @Override
    public IpReputation getIpReputation(String ip) {
        return blocklist.reputation(ip);
    }

    @Override
    public List<AnomalyRecord> listActiveAnomalies(String serverId) {
        return anomalies.listActive(serverId);
    }

    // ---- Anomaly history (Kafka) ----

    @Override
    public AnomalyRecord recordAnomaly(CriticalAnomalyPayload event) {
        return anomalies.record(event);
    }

    @Override
    public Optional<AnomalyRecord> resolveAnomaly(String anomalyId, Instant resolvedAt) {
        return anomalies.resolve(anomalyId, resolvedAt);
    }

    @Override
    public boolean recordChaos(ChaosEvent event) {
        return chaos.record(event);
    }

    // ---- Login ----

    @Override
    public AuthToken login(String username, String password) {
        return auth.login(username, password);
    }

    // ---- Users ----

    @Override
    public List<UserView> listUsers() {
        return users.list();
    }

    @Override
    public UserView getUser(UUID id) {
        return users.get(id);
    }

    @Override
    public UserView createUser(String username, String password, Set<Role> roles, String actor) {
        return users.create(username, password, roles, actor);
    }

    @Override
    public UserView updateUser(UUID id, boolean enabled, Set<Role> roles, String actor) {
        return users.update(id, enabled, roles, actor);
    }

    @Override
    public void resetUserPassword(UUID id, String newPassword, String actor) {
        users.resetPassword(id, newPassword, actor);
    }

    // ---- Rules ----

    @Override
    public List<ThresholdRule> listRules() {
        return rules.list();
    }

    @Override
    public ThresholdRule getRule(UUID id) {
        return rules.get(id);
    }

    @Override
    public ThresholdRule createRule(RuleRequest request, String actor) {
        return rules.create(request, actor);
    }

    @Override
    public ThresholdRule updateRule(UUID id, RuleRequest request, String actor) {
        return rules.update(id, request, actor);
    }

    @Override
    public void deleteRule(UUID id, String actor) {
        rules.delete(id, actor);
    }

    // ---- Blocklist ----

    @Override
    public List<BlockedIp> listActiveBlocks() {
        return blocklist.listActive();
    }

    @Override
    public BlockedIp blockIpManually(String ip, String serverId, String reason, int ttlMinutes, String actor) {
        return blocklist.blockManually(ip, serverId, reason, ttlMinutes, actor);
    }

    @Override
    public void unblockIpManually(String ip, String actor) {
        blocklist.unblockManually(ip, actor);
    }

    // ---- Audit ----

    @Override
    public List<AuditEntry> listAuditEntries(int limit) {
        return audit.latest(limit);
    }

    @Override
    public PageResult<AuditEntry> searchAuditEntries(String actor, String action, PageQuery page) {
        return audit.search(actor, action, page);
    }

    @Override
    public PageResult<AnomalyRecord> listAnomalies(String serverId, Instant from, PageQuery page) {
        return anomalies.history(serverId, from, page);
    }

    @Override
    public EngineStats getEngineStats() {
        return engine.stats();
    }
}
