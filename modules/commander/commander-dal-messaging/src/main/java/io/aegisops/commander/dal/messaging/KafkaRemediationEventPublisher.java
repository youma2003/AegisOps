package io.aegisops.commander.dal.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.aegisops.commander.dal.RemediationEventPublisher;
import io.aegisops.commander.infra.event.RemediationCompletedPayload;
import io.aegisops.core.infra.event.EventEnvelope;
import io.aegisops.core.infra.event.EventTypes;
import io.aegisops.core.infra.event.Sources;
import io.aegisops.core.infra.event.Topics;
import io.aegisops.core.infra.trace.TraceIds;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes AutoRemediationCompletedEvent on {@value Topics#REMEDIATION_COMPLETED}
 * (events/schemas/envelope.schema.json + remediation-completed.schema.json):
 * <ul>
 *   <li>value: the JSON envelope, absent fields left out (no {@code null}s);</li>
 *   <li>key: the serverId, like every event about a server, so its events stay in order on one partition;</li>
 *   <li>header {@code x-trace-id}: the same trace id as in the envelope (the current one from the logs, or a new one).</li>
 * </ul>
 * Waits for Kafka's acknowledgement, so a failure reaches the caller as {@link IllegalStateException}.
 * {@code aegis.events.enabled=false} switches it off (an app test without Kafka): then nothing is published.
 */
@Component
@ConditionalOnProperty(name = "aegis.events.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaRemediationEventPublisher implements RemediationEventPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final CommanderMessagingProperties properties;
    private final JsonMapper json = JsonMapper.builder()
            .changeDefaultPropertyInclusion(incl -> incl.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();

    public KafkaRemediationEventPublisher(KafkaTemplate<String, String> kafka, CommanderMessagingProperties properties) {
        this.kafka = kafka;
        this.properties = properties;
    }

    @Override
    public void remediationCompleted(RemediationCompletedPayload payload) {
        String trace = TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY));
        EventEnvelope<RemediationCompletedPayload> envelope =
                EventEnvelope.of(EventTypes.AUTO_REMEDIATION_COMPLETED, Sources.COMMANDER, trace, payload);

        ProducerRecord<String, String> record =
                new ProducerRecord<>(Topics.REMEDIATION_COMPLETED, payload.serverId(), json.writeValueAsString(envelope));
        record.headers().add(TraceIds.KAFKA_HEADER, trace.getBytes(StandardCharsets.UTF_8));

        String what = "AutoRemediationCompletedEvent of incident " + payload.incidentId();
        try {
            kafka.send(record).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(what + " interrupted", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(what + " was not acknowledged by Kafka", e);
        }
    }
}
