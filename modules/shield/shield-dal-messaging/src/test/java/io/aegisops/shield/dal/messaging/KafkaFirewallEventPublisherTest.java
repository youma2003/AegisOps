package io.aegisops.shield.dal.messaging;

import io.aegisops.core.infra.event.Topics;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.event.FirewallPayload;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The record handed to Kafka, checked field by field against events/examples/IpBlockedEvent.json. */
class KafkaFirewallEventPublisherTest {

    private static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z");

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final KafkaFirewallEventPublisher publisher =
            new KafkaFirewallEventPublisher(kafka, new ShieldMessagingProperties(Duration.ofSeconds(1)));

    @Test
    void ipBlocked_matchesTheContract() {
        acknowledge();
        BlockedIp block = BlockedIp.of("203.0.113.7", "web-01", "DDoS source (incident inc-77)", BlockSource.AI,
                "inc-77", T0, 60);

        publisher.ipBlocked(FirewallPayload.of(block), "a1b2c3d4e5f6");

        ProducerRecord<String, String> record = sent();
        assertThat(record.topic()).isEqualTo(Topics.FIREWALL_COMMANDS);
        assertThat(record.key()).isEqualTo("web-01");
        assertThat(new String(record.headers().lastHeader("x-trace-id").value(), StandardCharsets.UTF_8))
                .isEqualTo("a1b2c3d4e5f6");

        JsonNode json = JsonMapper.builder().build().readTree(record.value());
        assertThat(json.get("eventType").asString()).isEqualTo("IpBlockedEvent");
        assertThat(json.get("version").asInt()).isEqualTo(1);
        assertThat(json.get("source").asString()).isEqualTo("shield-app");
        assertThat(json.get("traceId").asString()).isEqualTo("a1b2c3d4e5f6");
        assertThat(json.get("eventId").asString()).hasSize(36);
        assertThat(Instant.parse(json.get("occurredAt").asString())).isNotNull();

        JsonNode payload = json.get("payload");
        assertThat(payload.get("ip").asString()).isEqualTo("203.0.113.7");
        assertThat(payload.get("serverId").asString()).isEqualTo("web-01");
        assertThat(payload.get("reason").asString()).isEqualTo("DDoS source (incident inc-77)");
        assertThat(payload.get("incidentId").asString()).isEqualTo("inc-77");
        assertThat(payload.get("blockedBy").asString()).isEqualTo("AI_COMMANDER");
        assertThat(payload.get("expiresAt").asString()).isEqualTo("2026-11-09T15:03:12Z");
    }

    @Test
    void ipUnblocked_allServersPermanentManual_leavesAbsentFieldsOut() {
        acknowledge();
        BlockedIp block = BlockedIp.of("2001:db8::1", null, "scanner", BlockSource.MANUAL, null, T0, 0);

        publisher.ipUnblocked(FirewallPayload.of(block), "a1b2c3d4e5f6");

        ProducerRecord<String, String> record = sent();
        assertThat(record.key()).isEqualTo(KafkaFirewallEventPublisher.ALL_SERVERS_KEY);
        JsonNode json = JsonMapper.builder().build().readTree(record.value());
        assertThat(json.get("eventType").asString()).isEqualTo("IpUnblockedEvent");
        JsonNode payload = json.get("payload");
        assertThat(payload.has("serverId")).isFalse();
        assertThat(payload.has("incidentId")).isFalse();
        assertThat(payload.has("expiresAt")).isFalse();
        assertThat(payload.get("blockedBy").asString()).isEqualTo("ADMIN");
    }

    @Test
    void anInvalidTraceId_isReplacedByANewOne() {
        acknowledge();

        publisher.ipBlocked(manual(), "not a trace id!");

        String header = new String(sent().headers().lastHeader("x-trace-id").value(), StandardCharsets.UTF_8);
        assertThat(header).matches("[0-9a-f]{12}");
    }

    @Test
    void kafkaFailure_reachesTheCaller() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertThatThrownBy(() -> publisher.ipBlocked(manual(), "a1b2c3d4e5f6"))
                .isInstanceOf(EventPublishException.class)
                .hasMessageContaining("203.0.113.9");
    }

    @Test
    void noAcknowledgementInTime_isAFailure() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        assertThatThrownBy(() -> publisher.ipBlocked(manual(), "a1b2c3d4e5f6"))
                .isInstanceOf(EventPublishException.class);
    }

    private static FirewallPayload manual() {
        return FirewallPayload.of(BlockedIp.of("203.0.113.9", null, "scan", BlockSource.MANUAL, null, T0, 0));
    }

    private void acknowledge() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
    }

    @SuppressWarnings("unchecked")
    private ProducerRecord<String, String> sent() {
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(captor.capture());
        return captor.getValue();
    }
}
