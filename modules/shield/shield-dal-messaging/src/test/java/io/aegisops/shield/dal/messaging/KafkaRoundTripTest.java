package io.aegisops.shield.dal.messaging;

import io.aegisops.core.infra.event.Topics;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.event.FirewallPayload;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** One IpBlockedEvent through a real broker (Docker must be running), read back by a plain consumer. */
@Testcontainers
class KafkaRoundTripTest {

    /** Same image as deploy/docker-compose.yml. */
    @Container
    static KafkaContainer broker = new KafkaContainer("apache/kafka:3.8.0");

    @Test
    void ipBlocked_arrivesOnTheTopic_withKeyAndTraceHeader() {
        Map<String, Object> producer = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        KafkaTemplate<String, String> template = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(producer));
        KafkaFirewallEventPublisher publisher =
                new KafkaFirewallEventPublisher(template, new ShieldMessagingProperties(Duration.ofSeconds(30)));

        BlockedIp block = BlockedIp.of("203.0.113.7", "web-01", "DDoS", BlockSource.AI, "inc-77",
                Instant.parse("2026-11-09T14:03:12Z"), 60);
        publisher.ipBlocked(FirewallPayload.of(block), "a1b2c3d4e5f6");

        Map<String, Object> consumer = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "round-trip-test",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> reader = new KafkaConsumer<>(consumer)) {
            reader.subscribe(List.of(Topics.FIREWALL_COMMANDS));
            ConsumerRecord<String, String> received = null;
            long deadline = System.currentTimeMillis() + 30_000;
            while (received == null && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> batch = reader.poll(Duration.ofMillis(500));
                if (!batch.isEmpty()) {
                    received = batch.iterator().next();
                }
            }

            assertThat(received).isNotNull();
            assertThat(received.key()).isEqualTo("web-01");
            assertThat(new String(received.headers().lastHeader("x-trace-id").value())).isEqualTo("a1b2c3d4e5f6");
            assertThat(received.value()).contains("\"eventType\":\"IpBlockedEvent\"", "\"ip\":\"203.0.113.7\"");
        } finally {
            template.destroy();
        }
    }
}
