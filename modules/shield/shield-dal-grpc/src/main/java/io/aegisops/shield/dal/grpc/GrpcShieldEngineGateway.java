package io.aegisops.shield.dal.grpc;

import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Blocklist;
import io.aegisops.proto.v1.Empty;
import io.aegisops.proto.v1.RuleSet;
import io.aegisops.proto.v1.Severity;
import io.aegisops.proto.v1.ShieldEngineServiceGrpc;
import io.aegisops.proto.v1.ShieldEngineServiceGrpc.ShieldEngineServiceBlockingStub;
import io.aegisops.shield.dal.api.ShieldEngineGateway;
import io.aegisops.shield.infra.EngineStats;
import io.aegisops.shield.infra.ThresholdRule;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * {@link ShieldEngineGateway} over gRPC: SyncRules and SyncBlocklist on the Quarkus shield-engine.
 * Every call carries a deadline, {@code x-trace-id} and, when configured, {@code x-internal-token}.
 * Any failure becomes an {@link EngineCallException}.
 */
@Component
public class GrpcShieldEngineGateway implements ShieldEngineGateway {

    static final Metadata.Key<String> TRACE_ID = Metadata.Key.of(TraceIds.GRPC_KEY, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> INTERNAL_TOKEN =
            Metadata.Key.of(Headers.INTERNAL_TOKEN, Metadata.ASCII_STRING_MARSHALLER);

    private final ShieldEngineServiceBlockingStub stub;
    private final ShieldEngineProperties properties;

    public GrpcShieldEngineGateway(ManagedChannel shieldEngineChannel, ShieldEngineProperties properties) {
        this.stub = ShieldEngineServiceGrpc.newBlockingStub(shieldEngineChannel);
        this.properties = properties;
    }

    @Override
    public void syncRules(long version, List<ThresholdRule> rules) {
        RuleSet request = RuleSet.newBuilder()
                .setVersion(version)
                .addAllRules(rules.stream().map(GrpcShieldEngineGateway::toProto).toList())
                .build();
        call("SyncRules", s -> s.syncRules(request));
    }

    @Override
    public void syncBlocklist(long version, Collection<String> ips) {
        Blocklist request = Blocklist.newBuilder().setVersion(version).addAllIps(ips).build();
        call("SyncBlocklist", s -> s.syncBlocklist(request));
    }

    /** Wire format of shield_engine.proto: metric and operator as text, severity as the shared enum. */
    static io.aegisops.proto.v1.ThresholdRule toProto(ThresholdRule rule) {
        return io.aegisops.proto.v1.ThresholdRule.newBuilder()
                .setRuleId(rule.id().toString())
                .setMetric(rule.metric().wire())
                .setOperator(rule.operator().name())
                .setValue(rule.value())
                .setWindowS(rule.windowS())
                .setSeverity(Severity.valueOf(rule.severity().name()))
                .setAnomalyType(rule.anomalyType().name())
                .build();
    }

    /** GetEngineStats: the engine's counters, mapped to shield's own record. */
    @Override
    public EngineStats stats() {
        io.aegisops.proto.v1.EngineStats reply = invoke("GetEngineStats", s -> s.getEngineStats(Empty.getDefaultInstance()));
        return new EngineStats(reply.getEventsPerSec(), reply.getAlertsLastHour(), reply.getRulesVersion());
    }

    /** A sync call: the engine must also answer success = true. */
    private void call(String rpc, Function<ShieldEngineServiceBlockingStub, ActionResult> send) {
        ActionResult result = invoke(rpc, send);
        if (!result.getSuccess()) {
            throw new EngineCallException(rpc + " refused by shield-engine: " + result.getMessage());
        }
    }

    /** Every call: deadline, trace id and internal token; any gRPC failure becomes an EngineCallException. */
    private <T> T invoke(String rpc, Function<ShieldEngineServiceBlockingStub, T> send) {
        try {
            return send.apply(stub
                    .withDeadlineAfter(properties.deadline().toMillis(), TimeUnit.MILLISECONDS)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata())));
        } catch (StatusRuntimeException e) {
            throw new EngineCallException(rpc + " to shield-engine failed: " + e.getStatus(), e);
        }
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
}
