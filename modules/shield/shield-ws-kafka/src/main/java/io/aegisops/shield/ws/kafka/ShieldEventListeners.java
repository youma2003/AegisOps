package io.aegisops.shield.ws.kafka;

import io.aegisops.core.infra.event.Topics;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.service.api.ShieldModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * shield's Kafka entry points, each one a facade call:
 * <ul>
 *   <li>{@code aegis.alerts.critical}: the engine detected an anomaly; it goes into the history with its suspect
 *       IPs (they feed GetIpReputation);</li>
 *   <li>{@code aegis.remediation.completed}: commander finished an incident; a RESOLVED one closes the anomaly
 *       (FAILED, COMPENSATED and ESCALATED leave it open);</li>
 *   <li>{@code aegis.chaos.lifecycle}: telemetry started or stopped a chaos; it goes into the audit trail.</li>
 * </ul>
 * Kafka may deliver a message twice: every facade call is idempotent (on the anomalyId or the eventId), so a
 * replay changes nothing. The envelope's trace id is in the logs and audit lines of the call.
 */
@Component
public class ShieldEventListeners {

    private static final Logger log = LoggerFactory.getLogger(ShieldEventListeners.class);

    private final ShieldModule shield;

    public ShieldEventListeners(ShieldModule shield) {
        this.shield = shield;
    }

    @KafkaListener(id = "shield-anomalies", topics = Topics.ALERTS_CRITICAL,
            groupId = "${spring.application.name:shield-app}")
    public void onCriticalAnomaly(String message) {
        ShieldEventMessages.criticalAnomaly(message).ifPresent(received -> withTrace(received.traceId(), () -> {
            AnomalyRecord saved = shield.recordAnomaly(received.payload());
            log.info("Anomaly {} ({} {} on {}) recorded, {} suspect IP(s)", saved.anomalyId(), saved.severity(),
                    saved.type(), saved.serverKey(), saved.suspectIps().size());
        }));
    }

    @KafkaListener(id = "shield-remediations", topics = Topics.REMEDIATION_COMPLETED,
            groupId = "${spring.application.name:shield-app}")
    public void onRemediationCompleted(String message) {
        ShieldEventMessages.remediationCompleted(message).ifPresent(received -> withTrace(received.traceId(), () -> {
            ShieldEventMessages.RemediationOutcome outcome = received.payload();
            if (!outcome.resolved()) {
                log.info("Incident {} ended {} for anomaly {}: the anomaly stays open", outcome.incidentId(),
                        outcome.status(), outcome.anomalyId());
                return;
            }
            Optional<AnomalyRecord> closed = shield.resolveAnomaly(outcome.anomalyId(), received.occurredAt());
            log.info(closed.isPresent() ? "Anomaly {} resolved by incident {}"
                    : "Anomaly {} (incident {}) was unknown or already closed", outcome.anomalyId(), outcome.incidentId());
        }));
    }

    @KafkaListener(id = "shield-chaos", topics = Topics.CHAOS_LIFECYCLE,
            groupId = "${spring.application.name:shield-app}")
    public void onChaos(String message) {
        ShieldEventMessages.chaos(message).ifPresent(received -> withTrace(received.traceId(), () -> {
            ChaosEvent chaos = received.payload();
            boolean added = shield.recordChaos(chaos);
            log.info("Chaos {} {} ({} on {}){}", chaos.chaosId(), chaos.phase(), chaos.type(), chaos.serverId(),
                    added ? "" : ": already recorded");
        }));
    }

    private static void withTrace(String traceId, Runnable work) {
        MDC.put(TraceIds.MDC_KEY, TraceIds.reuseOrCreate(traceId));
        try {
            work.run();
        } finally {
            MDC.remove(TraceIds.MDC_KEY);
        }
    }
}
