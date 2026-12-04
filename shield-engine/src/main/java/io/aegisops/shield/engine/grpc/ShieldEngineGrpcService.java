package io.aegisops.shield.engine.grpc;

import io.aegisops.proto.v1.ActionResult;
import io.aegisops.proto.v1.Blocklist;
import io.aegisops.proto.v1.Empty;
import io.aegisops.proto.v1.EngineStats;
import io.aegisops.proto.v1.RuleSet;
import io.aegisops.proto.v1.ShieldEngineServiceGrpc;
import io.aegisops.proto.v1.ThresholdRule;
import io.aegisops.shield.engine.EngineCounters;
import io.aegisops.shield.engine.detect.Detector;
import io.aegisops.shield.engine.detect.Rule;
import io.quarkus.grpc.GrpcService;
import io.grpc.stub.StreamObserver;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * ShieldEngineService (proto/aegisops/v1/shield_engine.proto), called by shield-app's shield-dal-grpc.
 * Each sync carries the whole set: it replaces the previous one, unless its version is older (then it is ignored
 * and still answered with success, since a newer set is already in place).
 * A set with an invalid rule is refused as a whole ({@code success = false}): the engine keeps the previous rules.
 */
@GrpcService
public class ShieldEngineGrpcService extends ShieldEngineServiceGrpc.ShieldEngineServiceImplBase {

    private static final Logger log = Logger.getLogger(ShieldEngineGrpcService.class);

    @Inject
    Detector detector;

    @Inject
    EngineCounters counters;

    @Override
    public void syncRules(RuleSet request, StreamObserver<ActionResult> response) {
        List<Rule> rules = new ArrayList<>();
        for (ThresholdRule r : request.getRulesList()) {
            try {
                rules.add(Rule.of(r.getRuleId(), r.getMetric(), r.getOperator(), r.getValue(), r.getWindowS(),
                        r.getSeverity().name(), r.getAnomalyType()));
            } catch (IllegalArgumentException e) {
                log.warnf("SyncRules v%d refused, rule %s: %s", request.getVersion(), r.getRuleId(), e.getMessage());
                reply(response, result(false, "rule " + r.getRuleId() + ": " + e.getMessage()));
                return;
            }
        }
        Detector.SyncResult applied = detector.replaceRules(request.getVersion(), rules);
        log.infof("SyncRules v%d: %d rule(s) %s", request.getVersion(), rules.size(), applied);
        reply(response, result(true, applied == Detector.SyncResult.APPLIED
                ? rules.size() + " rule(s) applied, version " + request.getVersion()
                : "version " + request.getVersion() + " is older than " + detector.rulesVersion() + ", ignored"));
    }

    @Override
    public void syncBlocklist(Blocklist request, StreamObserver<ActionResult> response) {
        Detector.SyncResult applied =
                detector.replaceBlocklist(request.getVersion(), new LinkedHashSet<>(request.getIpsList()));
        log.infof("SyncBlocklist v%d: %d IP(s) %s", request.getVersion(), request.getIpsCount(), applied);
        reply(response, result(true, applied == Detector.SyncResult.APPLIED
                ? request.getIpsCount() + " IP(s) blocked, version " + request.getVersion()
                : "version " + request.getVersion() + " is older than " + detector.blocklistVersion() + ", ignored"));
    }

    @Override
    public void getEngineStats(Empty request, StreamObserver<EngineStats> response) {
        reply(response, EngineStats.newBuilder()
                .setEventsPerSec(counters.eventsPerSec())
                .setAlertsLastHour(counters.alertsLastHour())
                .setRulesVersion(detector.rulesVersion())
                .build());
    }

    private static ActionResult result(boolean success, String message) {
        return ActionResult.newBuilder().setSuccess(success).setMessage(message).build();
    }

    private static <T> void reply(StreamObserver<T> response, T value) {
        response.onNext(value);
        response.onCompleted();
    }
}
