package io.aegisops.commander.ws.kafka;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.event.Topics;
import io.aegisops.core.infra.trace.TraceIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Entry point of the DDoS scenario for commander: shield-engine publishes a CriticalAnomalyDetectedEvent on
 * aegis.alerts.critical, and commander opens (and plans) the incident through its facade.
 * Safe to receive twice: openIncident is idempotent (one anomaly = one incident).
 */
@Component
class CriticalAlertListener {

    private static final Logger log = LoggerFactory.getLogger(CriticalAlertListener.class);

    private final CommanderModule commander;

    CriticalAlertListener(CommanderModule commander) {
        this.commander = commander;
    }

    @KafkaListener(topics = Topics.ALERTS_CRITICAL, groupId = "${spring.application.name:commander-app}")
    void onMessage(String message) {
        AlertMessages.parse(message).ifPresent(received -> {
            MDC.put(TraceIds.MDC_KEY, TraceIds.reuseOrCreate(received.traceId()));
            try {
                Incident incident = commander.openIncident(received.alert());
                log.info("Alert {} ({} {} on {}) -> incident {} {}", received.alert().anomalyId(),
                        received.alert().severity(), received.alert().anomalyType(), received.alert().serverId(),
                        incident.id(), incident.status());
            } finally {
                MDC.remove(TraceIds.MDC_KEY);
            }
        });
    }
}
