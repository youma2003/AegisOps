package io.aegisops.telemetry.api;

import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.telemetry.infra.ServerStatus;
import org.junit.jupiter.api.Test;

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
    void actionOutcomeNeedsMessageAndId() {
        new ActionOutcome(false, "probe unreachable", UUID.randomUUID());

        assertThrows(ValidationException.class, () -> new ActionOutcome(true, "", UUID.randomUUID()));
        assertThrows(ValidationException.class, () -> new ActionOutcome(true, "ok", null));
    }
}
