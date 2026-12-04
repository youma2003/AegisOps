package io.aegisops.commander.ws.kafka;

import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ValidationException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AlertMessagesTest {

    /** The contract's own example (events/examples), read from the repository. */
    private static String contractExample() throws IOException {
        Path file = Path.of("../../../events/examples/CriticalAnomalyDetectedEvent.json");
        return Files.readString(file);
    }

    @Test
    void readsTheContractExample() throws IOException {
        AlertMessages.Received received = AlertMessages.parse(contractExample()).orElseThrow();
        AnomalyAlert alert = received.alert();

        assertThat(received.traceId()).isEqualTo("a1b2c3d4e5f6");
        assertThat(alert.anomalyId()).isEqualTo("an-5521");
        assertThat(alert.serverId()).isEqualTo("web-01");
        assertThat(alert.anomalyType()).isEqualTo(AnomalyType.DDOS);
        assertThat(alert.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(alert.detectedAt()).isEqualTo(Instant.parse("2026-11-09T14:03:12.050Z"));
        assertThat(alert.observedValue()).isEqualTo(812);
        assertThat(alert.threshold()).isEqualTo(500);
        assertThat(alert.suspectIps()).containsExactly("203.0.113.7", "203.0.113.8", "203.0.113.9");
    }

    @Test
    void anotherEventType_isIgnored() {
        assertThat(AlertMessages.parse("{\"eventType\":\"ChaosInjectedEvent\",\"payload\":{}}")).isEmpty();
    }

    @Test
    void notJson_isRejected() {
        assertThatThrownBy(() -> AlertMessages.parse("not json")).isInstanceOf(ValidationException.class);
    }

    @Test
    void brokenPayload_isRejected() {
        String unknownType = "{\"eventType\":\"CriticalAnomalyDetectedEvent\",\"payload\":{\"anomalyId\":\"a\","
                + "\"serverId\":\"web-01\",\"anomalyType\":\"ALIENS\",\"severity\":\"CRITICAL\","
                + "\"detectedAt\":\"2026-11-09T14:03:12Z\",\"suspectIps\":[]}}";
        String badIp = unknownType.replace("ALIENS", "DDOS").replace("[]", "[\"999.1.1.1\"]");

        assertThatThrownBy(() -> AlertMessages.parse(unknownType)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> AlertMessages.parse(badIp)).isInstanceOf(ValidationException.class);
    }
}
