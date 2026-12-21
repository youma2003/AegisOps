package io.aegisops.shield.ws.kafka;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.shield.infra.event.ChaosEvent;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contract test: the example files of events/examples, exactly as the producers will send them. */
class ShieldEventMessagesTest {

    static String example(String name) throws IOException {
        return Files.readString(Path.of("../../../events/examples", name));
    }

    @Test
    void criticalAnomalyExample_isRead() throws IOException {
        ShieldEventMessages.Received<CriticalAnomalyPayload> received =
                ShieldEventMessages.criticalAnomaly(example("CriticalAnomalyDetectedEvent.json")).orElseThrow();

        CriticalAnomalyPayload p = received.payload();
        assertThat(received.traceId()).isEqualTo("a1b2c3d4e5f6");
        assertThat(p.anomalyId()).isEqualTo("an-5521");
        assertThat(p.serverId()).isEqualTo("web-01");
        assertThat(p.anomalyType()).isEqualTo(AnomalyType.DDOS);
        assertThat(p.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(p.detectedAt()).isEqualTo(Instant.parse("2026-11-09T14:03:12.050Z"));
        assertThat(p.metric()).isEqualTo("rps_per_ip");
        assertThat(p.observedValue()).isEqualTo(812);
        assertThat(p.threshold()).isEqualTo(500);
        assertThat(p.windowSeconds()).isEqualTo(5);
        assertThat(p.suspectIps()).containsExactly("203.0.113.7", "203.0.113.8", "203.0.113.9");
    }

    @Test
    void remediationExample_isRead() throws IOException {
        ShieldEventMessages.Received<ShieldEventMessages.RemediationOutcome> received =
                ShieldEventMessages.remediationCompleted(example("AutoRemediationCompletedEvent.json")).orElseThrow();

        assertThat(received.payload().anomalyId()).isEqualTo("an-5521");
        assertThat(received.payload().incidentId()).isEqualTo("inc-77");
        assertThat(received.payload().resolved()).isTrue();
        assertThat(received.occurredAt()).isEqualTo(Instant.parse("2026-11-09T14:03:16Z"));
    }

    @Test
    void chaosExamples_areRead() throws IOException {
        ChaosEvent started = ShieldEventMessages.chaos(example("ChaosInjectedEvent.json")).orElseThrow().payload();
        ChaosEvent stopped = ShieldEventMessages.chaos(example("ChaosStoppedEvent.json")).orElseThrow().payload();

        assertThat(started).isEqualTo(new ChaosEvent("6f1c2e7a-0000-4000-8000-000000000003", ChaosEvent.Phase.INJECTED,
                "c-91", "sc-ddos-web01", "web-01", "DDOS_FLOOD", 0.8,
                List.of("203.0.113.7", "203.0.113.8", "203.0.113.9"), "admin"));
        assertThat(stopped.phase()).isEqualTo(ChaosEvent.Phase.STOPPED);
    }

    @Test
    void chaos_optionalFieldsMayBeMissing_requiredOnesMayNot() throws IOException {
        String good = example("ChaosInjectedEvent.json");

        assertThat(ShieldEventMessages.chaos(good.replace("\"intensity\"", "\"x\"").replace("\"startedBy\"", "\"y\""))
                .orElseThrow().payload()).satisfies(c -> {
                    assertThat(c.intensity()).isNull();
                    assertThat(c.startedBy()).isNull();
                });
        for (String field : new String[]{"eventId", "chaosId", "serverId", "type"}) {
            assertThatThrownBy(() -> ShieldEventMessages.chaos(good.replace("\"" + field + "\"", "\"other\"")))
                    .as(field).isInstanceOf(ValidationException.class);
        }
        assertThatThrownBy(() -> ShieldEventMessages.chaos(good.replace("0.8", "\"high\"")))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void otherEventTypes_areIgnored() throws IOException {
        assertThat(ShieldEventMessages.criticalAnomaly(example("IpBlockedEvent.json"))).isEmpty();
        assertThat(ShieldEventMessages.chaos(example("IpBlockedEvent.json"))).isEmpty();
        assertThat(ShieldEventMessages.remediationCompleted(example("CriticalAnomalyDetectedEvent.json"))).isEmpty();
    }

    @Test
    void brokenMessages_areValidationErrors() throws IOException {
        String good = example("CriticalAnomalyDetectedEvent.json");
        for (String bad : new String[]{
                "{not json",
                good.replace("\"anomalyType\": \"DDOS\"", "\"anomalyType\": \"ALIENS\""),
                good.replace("\"detectedAt\": \"2026-11-09T14:03:12.050Z\"", "\"detectedAt\": \"yesterday\""),
                good.replace("\"203.0.113.8\"", "\"not-an-ip\""),
                good.replace("\"observedValue\": 812", "\"observedValue\": \"lots\""),
                "{\"eventType\":\"CriticalAnomalyDetectedEvent\",\"occurredAt\":\"2026-11-09T14:03:12Z\"}"}) {
            assertThatThrownBy(() -> ShieldEventMessages.criticalAnomaly(bad))
                    .as(bad).isInstanceOf(ValidationException.class);
        }
        assertThatThrownBy(() -> ShieldEventMessages.remediationCompleted(
                example("AutoRemediationCompletedEvent.json").replace("\"anomalyId\": \"an-5521\",", "")))
                .isInstanceOf(ValidationException.class);
    }
}
