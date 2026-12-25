package io.aegisops.commander.dal.messaging;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.DecidedBy;
import io.aegisops.commander.infra.RemediationOutcome;
import io.aegisops.commander.infra.event.RemediationCompletedPayload;
import io.aegisops.core.infra.event.Topics;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The record handed to Kafka, checked field by field against events/examples/AutoRemediationCompletedEvent.json. */
class KafkaRemediationEventPublisherTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final KafkaRemediationEventPublisher publisher =
            new KafkaRemediationEventPublisher(kafka, new CommanderMessagingProperties(Duration.ofSeconds(1)));

    private static RemediationCompletedPayload example() {
        return new RemediationCompletedPayload("inc-77", "an-5521", "web-01", RemediationOutcome.RESOLVED,
                "Volumetric DDoS from 3 IPs", "RB-01", DecidedBy.LLM,
                List.of(new RemediationCompletedPayload.Action(1, ActionType.BLOCK_IP, "203.0.113.7", "OK",
                        Instant.parse("2026-11-09T14:03:14Z"))),
                4120L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void remediationCompleted_matchesTheContract() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        publisher.remediationCompleted(example());

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(sent.capture());
        ProducerRecord<String, String> record = sent.getValue();
        assertThat(record.topic()).isEqualTo(Topics.REMEDIATION_COMPLETED).isEqualTo("aegis.remediation.completed");
        assertThat(record.key()).isEqualTo("web-01");

        JsonNode root = JsonMapper.builder().build().readTree(record.value());
        assertThat(root.get("eventType").asString()).isEqualTo("AutoRemediationCompletedEvent");
        assertThat(root.get("version").asInt()).isEqualTo(1);
        assertThat(root.get("source").asString()).isEqualTo("commander-app");
        String trace = root.get("traceId").asString();
        assertThat(new String(record.headers().lastHeader("x-trace-id").value(), StandardCharsets.UTF_8)).isEqualTo(trace);

        JsonNode p = root.get("payload");
        assertThat(p.get("incidentId").asString()).isEqualTo("inc-77");
        assertThat(p.get("anomalyId").asString()).isEqualTo("an-5521");
        assertThat(p.get("serverId").asString()).isEqualTo("web-01");
        assertThat(p.get("status").asString()).isEqualTo("RESOLVED");
        assertThat(p.get("decidedBy").asString()).isEqualTo("LLM");
        assertThat(p.get("runbookId").asString()).isEqualTo("RB-01");
        assertThat(p.get("durationMs").asLong()).isEqualTo(4120);
        JsonNode action = p.get("actions").get(0);
        assertThat(action.get("order").asInt()).isEqualTo(1);
        assertThat(action.get("type").asString()).isEqualTo("BLOCK_IP");
        assertThat(action.get("target").asString()).isEqualTo("203.0.113.7");
        assertThat(action.get("result").asString()).isEqualTo("OK");
        assertThat(Instant.parse(action.get("at").asString())).isEqualTo(Instant.parse("2026-11-09T14:03:14Z"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void absentFields_areLeftOut() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        publisher.remediationCompleted(new RemediationCompletedPayload("inc-1", "an-1", "web-01",
                RemediationOutcome.ESCALATED, null, null, DecidedBy.FALLBACK, List.of(), null));

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(sent.capture());
        JsonNode p = JsonMapper.builder().build().readTree(sent.getValue().value()).get("payload");
        assertThat(p.has("rootCause")).isFalse();
        assertThat(p.has("durationMs")).isFalse();
        assertThat(p.get("actions").isArray()).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void kafkaDown_isReportedToTheCaller() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        assertThatThrownBy(() -> publisher.remediationCompleted(example()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inc-77");
    }
}
