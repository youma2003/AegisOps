package io.aegisops.telemetry.dal.messaging;

import io.aegisops.core.infra.event.Topics;
import io.aegisops.telemetry.infra.ChaosType;
import io.aegisops.telemetry.infra.event.ChaosLifecyclePayload;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KafkaTelemetryEventPublisherTest {

    @Mock KafkaTemplate<String, String> kafka;

    private KafkaTelemetryEventPublisher publisher;
    private final ChaosLifecyclePayload ddos = new ChaosLifecyclePayload("c-1", "DDoS on web-01", "web-01",
            ChaosType.DDOS_FLOOD, 0.8, List.of("203.0.113.7", "198.51.100.23"), "alice");

    @BeforeEach
    void setUp() {
        publisher = new KafkaTelemetryEventPublisher(kafka);
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void chaosInjected_isAnEnvelope_onTheLifecycleTopic_keyedByServer() {
        ProducerRecord<String, String> record = send(() -> publisher.chaosInjected(ddos));

        assertThat(record.topic()).isEqualTo(Topics.CHAOS_LIFECYCLE);
        assertThat(record.key()).isEqualTo("web-01");

        JsonNode event = JsonMapper.builder().build().readTree(record.value());
        assertThat(event.get("eventType").asString()).isEqualTo("ChaosInjectedEvent");
        assertThat(event.get("version").asInt()).isEqualTo(1);
        assertThat(event.get("source").asString()).isEqualTo("telemetry-app");
        assertThat(event.get("eventId").asString()).hasSize(36);
        assertThat(event.get("occurredAt").asString()).matches("\\d{4}-\\d\\d-\\d\\dT.*Z");
        JsonNode payload = event.get("payload");
        assertThat(payload.get("chaosId").asString()).isEqualTo("c-1");
        assertThat(payload.get("serverId").asString()).isEqualTo("web-01");
        assertThat(payload.get("type").asString()).isEqualTo("DDOS_FLOOD");
        assertThat(payload.get("intensity").asDouble()).isEqualTo(0.8);
        assertThat(payload.get("attackerIps")).hasSize(2);
    }

    @Test
    void traceId_comesFromTheRequest_andIsAlsoAHeader() {
        MDC.put("traceId", "a1b2c3d4e5f6");

        ProducerRecord<String, String> record = send(() -> publisher.chaosStopped(ddos));

        assertThat(new String(record.headers().lastHeader("x-trace-id").value(), StandardCharsets.UTF_8))
                .isEqualTo("a1b2c3d4e5f6");
        assertThat(record.value()).contains("\"traceId\":\"a1b2c3d4e5f6\"", "\"eventType\":\"ChaosStoppedEvent\"");
    }

    @Test
    void kafkaFailure_isLogged_notThrown() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertThatCode(() -> publisher.chaosInjected(ddos)).doesNotThrowAnyException();
    }

    @SuppressWarnings("unchecked")
    private ProducerRecord<String, String> send(Runnable action) {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture((SendResult<String, String>) null));
        action.run();
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(captor.capture());
        return captor.getValue();
    }
}
