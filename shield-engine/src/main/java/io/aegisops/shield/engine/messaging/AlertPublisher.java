package io.aegisops.shield.engine.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.aegisops.shield.engine.EngineCounters;
import io.aegisops.shield.engine.detect.Detection;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * Publishes CriticalAnomalyDetectedEvent on aegis.alerts.critical (events/schemas/critical-anomaly.schema.json):
 * key = serverId, header x-trace-id = the envelope's traceId, which continues the trace of the telemetry event
 * that triggered it.
 */
@ApplicationScoped
public class AlertPublisher {

    static final String EVENT_TYPE = "CriticalAnomalyDetectedEvent";
    static final String TRACE_HEADER = "x-trace-id";
    private static final Pattern TRACE_FORMAT = Pattern.compile("[0-9a-f]{12,32}");
    private static final Logger log = Logger.getLogger(AlertPublisher.class);

    @Inject
    @Channel("alerts-critical")
    Emitter<String> alerts;

    @Inject
    ObjectMapper json;

    @Inject
    Clock clock;

    @Inject
    EngineCounters counters;

    public void publish(Detection d) {
        String traceId = d.traceId() != null && TRACE_FORMAT.matcher(d.traceId()).matches() ? d.traceId() : newTraceId();
        String body = envelope(d, traceId);
        OutgoingKafkaRecordMetadata<String> kafka = OutgoingKafkaRecordMetadata.<String>builder()
                .withKey(d.serverId())
                .withHeaders(new RecordHeaders().add(TRACE_HEADER, traceId.getBytes(StandardCharsets.UTF_8)))
                .build();
        alerts.send(Message.of(body).addMetadata(kafka)
                .withAck(() -> CompletableFuture.completedFuture(null))
                .withNack(e -> {
                    log.errorf("Alert %s for %s could not be published: %s", d.anomalyId(), d.serverId(), e.toString());
                    return CompletableFuture.completedFuture(null);
                }));
        counters.alertSent();
        log.infof("ALERT %s %s on %s (rule %s, %s = %s, threshold %s)%s [trace %s]", d.severity(), d.anomalyType(),
                d.serverId(), d.ruleId(), d.metric(), d.observedValue(), d.threshold(),
                d.suspectIps().isEmpty() ? "" : " suspects " + d.suspectIps(), traceId);
    }

    String envelope(Detection d, String traceId) {
        ObjectNode root = json.createObjectNode();
        root.put("eventId", UUID.randomUUID().toString());
        root.put("eventType", EVENT_TYPE);
        root.put("version", 1);
        root.put("occurredAt", clock.instant().toString());
        root.put("traceId", traceId);
        root.put("source", "shield-engine");
        ObjectNode p = root.putObject("payload");
        p.put("anomalyId", d.anomalyId());
        p.put("serverId", d.serverId());
        p.put("anomalyType", d.anomalyType());
        p.put("severity", d.severity());
        p.put("detectedAt", d.detectedAt().toString());
        p.put("ruleId", d.ruleId());
        p.put("metric", d.metric());
        p.put("observedValue", d.observedValue());
        p.put("threshold", d.threshold());
        if (d.windowSeconds() != null) {
            p.put("windowSeconds", d.windowSeconds());
        }
        d.suspectIps().forEach(p.putArray("suspectIps")::add);
        if (d.suspectIps().isEmpty()) {
            p.putArray("suspectIps");
        }
        return root.toString();
    }

    /** 12 lowercase hex characters, the platform's format. No static Random: native images refuse one. */
    private static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
