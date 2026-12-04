package io.aegisops.telemetry.dal.messaging;

import io.aegisops.core.infra.event.EventEnvelope;
import io.aegisops.core.infra.event.EventTypes;
import io.aegisops.core.infra.event.Sources;
import io.aegisops.core.infra.event.Topics;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.telemetry.dal.TelemetryEventPublisher;
import io.aegisops.telemetry.infra.event.ChaosLifecyclePayload;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * {@link TelemetryEventPublisher} over Kafka: wraps the payload in the common envelope (eventId, occurredAt, traceId,
 * source = telemetry-app) and sends it to aegis.chaos.lifecycle.
 *
 * <ul>
 *   <li>Record key = the server key (payload.serverId): all events of one server stay in order on one partition.</li>
 *   <li>Trace id: the current request's (MDC), else a new one; also sent as the x-trace-id header.</li>
 *   <li>Fire-and-forget: a Kafka failure is logged, not thrown, so it never undoes a chaos the probe already runs.
 *       The guaranteed version (an outbox table) is planned with the resilience work.</li>
 * </ul>
 */
@Component
public class KafkaTelemetryEventPublisher implements TelemetryEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaTelemetryEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json = JsonMapper.builder().build();

    public KafkaTelemetryEventPublisher(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void chaosInjected(ChaosLifecyclePayload payload) {
        publish(EventTypes.CHAOS_INJECTED, payload);
    }

    @Override
    public void chaosStopped(ChaosLifecyclePayload payload) {
        publish(EventTypes.CHAOS_STOPPED, payload);
    }

    private void publish(String eventType, ChaosLifecyclePayload payload) {
        String traceId = TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY));
        EventEnvelope<ChaosLifecyclePayload> envelope = EventEnvelope.of(eventType, Sources.TELEMETRY, traceId, payload);

        ProducerRecord<String, String> record =
                new ProducerRecord<>(Topics.CHAOS_LIFECYCLE, payload.serverId(), json.writeValueAsString(envelope));
        record.headers().add(TraceIds.KAFKA_HEADER, traceId.getBytes(StandardCharsets.UTF_8));

        kafka.send(record).whenComplete((result, error) -> {
            if (error != null) {
                log.error("{} {} for {} not published: {}", eventType, payload.chaosId(), payload.serverId(),
                        error.toString());
            } else {
                log.info("{} {} published for {}", eventType, payload.chaosId(), payload.serverId());
            }
        });
    }
}
