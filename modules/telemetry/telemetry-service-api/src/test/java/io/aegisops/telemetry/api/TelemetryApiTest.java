package io.aegisops.telemetry.api;

import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import io.aegisops.telemetry.infra.ChaosType;
import io.aegisops.telemetry.infra.ServerStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TelemetryApiTest {

    @Test
    void remediationCommandNeedsEveryField() {
        UUID incident = UUID.randomUUID();
        new RemediationCommand("web-01", incident, "DDoS detected", incident + "-1");

        assertThrows(ValidationException.class, () -> new RemediationCommand(" ", incident, "r", "k"));
        assertThrows(ValidationException.class, () -> new RemediationCommand("web-01", null, "r", "k"));
        assertThrows(ValidationException.class, () -> new RemediationCommand("web-01", incident, "r", ""));
    }

    @Test
    void serverViewNeighboursNeverNullAndImmutable() {
        assertTrue(new ServerView("web-01", "Web 01", "eu-1", ServerStatus.UP, null).neighbours().isEmpty());

        List<String> source = new ArrayList<>(List.of("db-01"));
        ServerView view = new ServerView("web-01", "Web 01", "eu-1", ServerStatus.UP, source);
        source.add("lb-01");
        assertEquals(List.of("db-01"), view.neighbours());
        assertThrows(UnsupportedOperationException.class, () -> view.neighbours().add("x"));
    }

    @Test
    void chaosViewsAndCommand() {
        ChaosScenarioView ddos = new ChaosScenarioView("DDoS on web-01", ChaosType.DDOS_FLOOD, 0.8, 60, "web-01",
                List.of("203.0.113.7"));
        assertEquals(List.of("203.0.113.7"), ddos.attackerIps());
        assertTrue(new ChaosScenarioView("CPU on web-01", ChaosType.CPU_SPIKE, 0.5, 30, "web-01", null)
                .attackerIps().isEmpty());
        assertThrows(ValidationException.class, () -> new ChaosScenarioView("DDoS", ChaosType.DDOS_FLOOD, 0.8, 60,
                "web-01", List.of("not-an-ip")));

        Instant t0 = Instant.parse("2026-12-04T10:00:00Z");
        new ChaosRunView("DDoS on web-01", "c-91", ChaosRunStatus.RUNNING, "alice", t0, null);
        assertThrows(ValidationException.class, () -> new ChaosRunView("DDoS on web-01", "c-91",
                ChaosRunStatus.RUNNING, "alice", t0, t0.plusSeconds(60)));

        new StartChaosCommand("DDoS on web-01", "alice");
        assertThrows(ValidationException.class, () -> new StartChaosCommand(" ", "alice"));
        assertThrows(ValidationException.class, () -> new StartChaosCommand("DDoS on web-01", null));
    }

    @Test
    void actionOutcomeNeedsMessageAndId() {
        new ActionOutcome(false, "probe unreachable", UUID.randomUUID());

        assertThrows(ValidationException.class, () -> new ActionOutcome(true, "", UUID.randomUUID()));
        assertThrows(ValidationException.class, () -> new ActionOutcome(true, "ok", null));
    }
}
