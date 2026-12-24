package io.aegisops.shield.ws.kafka;

import io.aegisops.core.infra.event.Topics;
import io.aegisops.shield.service.api.ShieldModule;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * The listeners in a Spring context against a real Kafka (Docker must be running): the contract's example events
 * reach the facade, and a broken message ends on the .dlq topic instead of blocking the partition.
 */
@SpringBootTest(classes = ShieldKafkaListenersTest.TestApp.class, properties = {
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.application.name=shield-kafka-test"})
class ShieldKafkaListenersTest {

    @SpringBootApplication
    static class TestApp {
    }

    /** Same image as deploy/docker-compose.yml; started once, stopped when the JVM exits. */
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

    static {
        KAFKA.start();
    }

    @MockitoBean
    ShieldModule shield;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Test
    void contractExamples_reachTheFacade() throws Exception {
        kafka.send(Topics.ALERTS_CRITICAL, "web-01", ShieldEventMessagesTest.example("CriticalAnomalyDetectedEvent.json"));
        kafka.send(Topics.REMEDIATION_COMPLETED, "web-01",
                ShieldEventMessagesTest.example("AutoRemediationCompletedEvent.json"));

        kafka.send(Topics.CHAOS_LIFECYCLE, "web-01", ShieldEventMessagesTest.example("ChaosInjectedEvent.json"));

        verify(shield, timeout(30_000)).recordChaos(argThat(c -> c.chaosId().equals("c-91")));
        verify(shield, timeout(30_000)).recordAnomaly(argThat(p -> p.anomalyId().equals("an-5521")
                && p.suspectIps().size() == 3));
        verify(shield, timeout(30_000)).resolveAnomaly("an-5521", Instant.parse("2026-11-09T14:03:16Z"));
    }

    @Test
    void brokenMessage_goesToTheDlq() {
        kafka.send(Topics.ALERTS_CRITICAL, "web-01", "{\"eventType\":\"CriticalAnomalyDetectedEvent\", oops");

        try (KafkaConsumer<String, String> dlq = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlq-reader",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            dlq.subscribe(List.of(Topics.dlq(Topics.ALERTS_CRITICAL)));
            String found = null;
            long deadline = System.currentTimeMillis() + 30_000;
            while (found == null && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> batch = dlq.poll(Duration.ofMillis(500));
                for (var record : batch) {
                    if (record.value().contains("oops")) {
                        found = record.value();
                    }
                }
            }
            assertThat(found).as("the broken message on aegis.alerts.critical.dlq").isNotNull();
        }
    }
}
