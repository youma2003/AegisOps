package io.aegisops.shield.dal.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.aegisops.core.infra.event.EventEnvelope;
import io.aegisops.core.infra.event.EventTypes;
import io.aegisops.core.infra.event.Sources;
import io.aegisops.core.infra.event.Topics;
import io.aegisops.core.infra.trace.TraceIds;
import io.aegisops.shield.dal.api.FirewallEventPublisher;
import io.aegisops.shield.infra.event.FirewallPayload;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes IpBlockedEvent / IpUnblockedEvent on {@value Topics#FIREWALL_COMMANDS}
 * (events/schemas/envelope.schema.json + firewall-command.schema.json):
 * <ul>
 *   <li>value: the JSON envelope, absent fields left out (no {@code null}s);</li>
 *   <li>key: the serverId, or {@value #ALL_SERVERS_KEY} for a block on every server, so the block and the unblock of
 *       one target land on the same partition and are read in order;</li>
 *   <li>header {@code x-trace-id}: the same trace id as in the envelope.</li>
 * </ul>
 * Waits for Kafka's acknowledgement, so a failure reaches the caller as {@link EventPublishException}.
 */
@Component
public class KafkaFirewallEventPublisher implements FirewallEventPublisher {

    /** Kafka key of a block that applies to every server (serverId null). */
    public static final String ALL_SERVERS_KEY = "*";

    private final KafkaTemplate<String, String> kafka;
    private final ShieldMessagingProperties properties;
    private final JsonMapper json = JsonMapper.builder()
            .changeDefaultPropertyInclusion(incl -> incl.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();

    public KafkaFirewallEventPublisher(KafkaTemplate<String, String> kafka, ShieldMessagingProperties properties) {
        this.kafka = kafka;
        this.properties = properties;
    }

    @Override
    public void ipBlocked(FirewallPayload payload, String traceId) {
        publish(EventTypes.IP_BLOCKED, payload, traceId);
    }

    @Override
    public void ipUnblocked(FirewallPayload payload, String traceId) {
        publish(EventTypes.IP_UNBLOCKED, payload, traceId);
    }

    private void publish(String eventType, FirewallPayload payload, String traceId) {
        String trace = TraceIds.reuseOrCreate(traceId);
        EventEnvelope<FirewallPayload> envelope = EventEnvelope.of(eventType, Sources.SHIELD, trace, payload);
        String key = payload.serverId() == null ? ALL_SERVERS_KEY : payload.serverId();

        ProducerRecord<String, String> record =
                new ProducerRecord<>(Topics.FIREWALL_COMMANDS, key, json.writeValueAsString(envelope));
        record.headers().add(TraceIds.KAFKA_HEADER, trace.getBytes(StandardCharsets.UTF_8));

        try {
            kafka.send(record).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EventPublishException(eventType + " for " + payload.ip() + " interrupted", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new EventPublishException(eventType + " for " + payload.ip() + " was not acknowledged by Kafka", e);
        }
    }
}
