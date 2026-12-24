package io.aegisops.shield.service.grpc.cli;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.GrpcErrorKeys;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Anomaly;
import io.aegisops.proto.v1.BlockIpRequest;
import io.aegisops.proto.v1.IpRef;
import io.aegisops.proto.v1.ServerRef;
import io.aegisops.proto.v1.ShieldServiceGrpc;
import io.aegisops.proto.v1.ShieldServiceGrpc.ShieldServiceBlockingStub;
import io.aegisops.proto.v1.UnblockIpRequest;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.EngineStats;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import io.aegisops.shield.service.api.AuthToken;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.service.api.UserView;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * {@link ShieldModule} for commander-app: the four AI tools of ShieldService (proto/aegisops/v1/shield.proto) are
 * called on shield-app over gRPC; the other facade methods are not offered remotely and throw
 * {@link UnsupportedOperationException} (they are the dashboard's, through shield's REST API).
 * <p>
 * Errors come back as the same {@link AegisException} shield threw (type and detail, read from the trailers).
 * Shield unreachable or too slow: {@link #SHIELD_UNAVAILABLE} (503), so the AI's saga can retry or compensate.
 * <p>
 * The proto carries less than the facade's records, so what is not sent is filled in:
 * <ul>
 *   <li>{@code blockIp}: the block's id is the real one ({@code action_id}); {@code blockedAt} is this side's
 *       clock and {@code expiresAt} is computed from the TTL, both close to shield's values;</li>
 *   <li>{@code listActiveAnomalies}: {@code observedValue}, {@code threshold} and {@code suspectIps} are not sent
 *       (0, 0 and empty); the record id is derived from the anomaly id.</li>
 * </ul>
 */
public class GrpcShieldModuleClient implements ShieldModule {

    public static final ErrorType SHIELD_UNAVAILABLE = new ErrorType("shield-unavailable", "Shield unavailable", 503);
    /** Shield refused the call itself (wrong internal token, or an error it did not describe). */
    public static final ErrorType SHIELD_CALL_FAILED = new ErrorType("shield-call-failed", "Shield call failed", 502);

    static final Metadata.Key<String> TRACE_ID = Metadata.Key.of(TraceIds.GRPC_KEY, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> INTERNAL_TOKEN =
            Metadata.Key.of(Headers.INTERNAL_TOKEN, Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> ERROR_TYPE =
            Metadata.Key.of(GrpcErrorKeys.TYPE, Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> ERROR_TITLE =
            Metadata.Key.of(GrpcErrorKeys.TITLE, Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> ERROR_STATUS =
            Metadata.Key.of(GrpcErrorKeys.STATUS, Metadata.ASCII_STRING_MARSHALLER);

    private final ShieldServiceBlockingStub stub;
    private final ShieldClientProperties properties;
    private final Clock clock;

    public GrpcShieldModuleClient(ManagedChannel shieldChannel, ShieldClientProperties properties, Clock clock) {
        this.stub = ShieldServiceGrpc.newBlockingStub(shieldChannel);
        this.properties = properties;
        this.clock = clock;
    }

    // ---- The AI tools, over gRPC ----

    @Override
    public BlockedIp blockIp(String ip, String serverId, String reason, String incidentId, int ttlMinutes,
                             String idempotencyKey) {
        BlockIpRequest request = BlockIpRequest.newBuilder()
                .setIp(text(ip)).setServerId(text(serverId)).setReason(text(reason))
                .setIncidentId(text(incidentId)).setTtlMinutes(ttlMinutes).setIdempotencyKey(text(idempotencyKey))
                .build();
        ActionResult result = call(s -> s.blockIp(request));
        Instant now = clock.instant();
        return new BlockedIp(UUID.fromString(result.getActionId()), ip, serverId, reason, BlockSource.AI, incidentId,
                now, ttlMinutes > 0 ? now.plusSeconds(ttlMinutes * 60L) : null);
    }

    @Override
    public void unblockIp(String ip, String incidentId, String idempotencyKey) {
        UnblockIpRequest request = UnblockIpRequest.newBuilder()
                .setIp(text(ip)).setIncidentId(text(incidentId)).setIdempotencyKey(text(idempotencyKey)).build();
        call(s -> s.unblockIp(request));
    }

    @Override
    public IpReputation getIpReputation(String ip) {
        io.aegisops.proto.v1.IpReputation reply = call(s -> s.getIpReputation(IpRef.newBuilder().setIp(text(ip)).build()));
        return new IpReputation(reply.getIp(), reply.getBlocked(), reply.getAnomaliesLast24H());
    }

    @Override
    public List<AnomalyRecord> listActiveAnomalies(String serverId) {
        return call(s -> s.listActiveAnomalies(ServerRef.newBuilder().setServerId(text(serverId)).build()))
                .getAnomaliesList().stream().map(GrpcShieldModuleClient::fromProto).toList();
    }

    static AnomalyRecord fromProto(Anomaly a) {
        return new AnomalyRecord(UUID.nameUUIDFromBytes(a.getAnomalyId().getBytes(StandardCharsets.UTF_8)),
                a.getAnomalyId(), a.getServerId(), AnomalyType.valueOf(a.getType()),
                Severity.valueOf(a.getSeverity().name()), 0, 0, List.of(),
                Instant.ofEpochMilli(a.getDetectedAtMs()), null);
    }

    // ---- Not offered over gRPC (ShieldService has no such RPC) ----

    @Override
    public AnomalyRecord recordAnomaly(CriticalAnomalyPayload event) {
        throw notRemote("recordAnomaly");
    }

    @Override
    public Optional<AnomalyRecord> resolveAnomaly(String anomalyId, Instant resolvedAt) {
        throw notRemote("resolveAnomaly");
    }

    @Override
    public PageResult<AnomalyRecord> listAnomalies(String serverId, Instant from, PageQuery page) {
        throw notRemote("listAnomalies");
    }

    @Override
    public EngineStats getEngineStats() {
        throw notRemote("getEngineStats");
    }

    @Override
    public AuthToken login(String username, String password) {
        throw notRemote("login");
    }

    @Override
    public List<ThresholdRule> listRules() {
        throw notRemote("listRules");
    }

    @Override
    public ThresholdRule getRule(UUID id) {
        throw notRemote("getRule");
    }

    @Override
    public ThresholdRule createRule(RuleRequest request, String actor) {
        throw notRemote("createRule");
    }

    @Override
    public ThresholdRule updateRule(UUID id, RuleRequest request, String actor) {
        throw notRemote("updateRule");
    }

    @Override
    public void deleteRule(UUID id, String actor) {
        throw notRemote("deleteRule");
    }

    @Override
    public List<BlockedIp> listActiveBlocks() {
        throw notRemote("listActiveBlocks");
    }

    @Override
    public BlockedIp blockIpManually(String ip, String serverId, String reason, int ttlMinutes, String actor) {
        throw notRemote("blockIpManually");
    }

    @Override
    public void unblockIpManually(String ip, String actor) {
        throw notRemote("unblockIpManually");
    }

    @Override
    public List<AuditEntry> listAuditEntries(int limit) {
        throw notRemote("listAuditEntries");
    }

    @Override
    public PageResult<AuditEntry> searchAuditEntries(String actor, String action, PageQuery page) {
        throw notRemote("searchAuditEntries");
    }

    @Override
    public boolean recordChaos(ChaosEvent event) {
        throw notRemote("recordChaos");
    }

    @Override
    public List<UserView> listUsers() {
        throw notRemote("listUsers");
    }

    @Override
    public UserView getUser(UUID id) {
        throw notRemote("getUser");
    }

    @Override
    public UserView createUser(String username, String password, Set<Role> roles, String actor) {
        throw notRemote("createUser");
    }

    @Override
    public UserView updateUser(UUID id, boolean enabled, Set<Role> roles, String actor) {
        throw notRemote("updateUser");
    }

    @Override
    public void resetUserPassword(UUID id, String newPassword, String actor) {
        throw notRemote("resetUserPassword");
    }

    // ---- Plumbing ----

    private <T> T call(Function<ShieldServiceBlockingStub, T> rpc) {
        try {
            return rpc.apply(stub
                    .withDeadlineAfter(properties.deadline().toMillis(), TimeUnit.MILLISECONDS)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata())));
        } catch (StatusRuntimeException e) {
            throw toAegis(e);
        }
    }

    /** Rebuilds shield's own error when the trailers carry it; otherwise classifies the gRPC status. */
    static AegisException toAegis(StatusRuntimeException e) {
        Metadata trailers = e.getTrailers();
        String detail = e.getStatus().getDescription();
        if (trailers != null && trailers.get(ERROR_TYPE) != null) {
            try {
                ErrorType type = new ErrorType(trailers.get(ERROR_TYPE), trailers.get(ERROR_TITLE),
                        Integer.parseInt(trailers.get(ERROR_STATUS)));
                return new AegisException(type, detail, e);
            } catch (IllegalArgumentException | NullPointerException malformed) {
                // fall through: treat as an undescribed failure
            }
        }
        Status.Code code = e.getStatus().getCode();
        if (code == Status.Code.UNAVAILABLE || code == Status.Code.DEADLINE_EXCEEDED) {
            return new AegisException(SHIELD_UNAVAILABLE, "shield-app did not answer (" + code + ")", e);
        }
        return new AegisException(SHIELD_CALL_FAILED, "shield-app refused the call: " + code
                + (detail == null ? "" : " " + detail), e);
    }

    private Metadata metadata() {
        Metadata md = new Metadata();
        md.put(TRACE_ID, TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY)));
        String token = properties.internalToken();
        if (token != null && !token.isBlank()) {
            md.put(INTERNAL_TOKEN, token);
        }
        return md;
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static UnsupportedOperationException notRemote(String method) {
        return new UnsupportedOperationException("ShieldModule." + method
                + " is not offered over gRPC (ShieldService); use shield-app's REST API or the local module");
    }
}
