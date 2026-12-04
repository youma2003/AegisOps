package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ValidationException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TelemetryInfraTest {

    private static final UUID WEB01 = UUID.randomUUID();
    private static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z");

    @Test
    void serverKeyFormat() {
        Server s = new Server(WEB01, "web-01", "Web 01", "eu-1", ServerStatus.UP, 20, 40);
        assertEquals(ServerStatus.ISOLATED, s.withStatus(ServerStatus.ISOLATED).status());

        assertThrows(ValidationException.class,
                () -> new Server(WEB01, "Web 01", "Web 01", "eu-1", ServerStatus.UP, 20, 40));
        assertThrows(ValidationException.class,
                () -> new Server(WEB01, "web-01", "Web 01", "eu-1", ServerStatus.UP, 120, 40));
    }

    @Test
    void attackerIpsOnlyForDdos() {
        ChaosScenario ddos = new ChaosScenario(UUID.randomUUID(), "DDoS web-01", ChaosType.DDOS_FLOOD, 0.8, 0,
                WEB01, List.of("203.0.113.7"));
        assertTrue(ddos.runsUntilStopped());

        assertThrows(ValidationException.class, () -> new ChaosScenario(UUID.randomUUID(), "DDoS", ChaosType.DDOS_FLOOD,
                0.8, 60, WEB01, List.of()));
        assertThrows(ValidationException.class, () -> new ChaosScenario(UUID.randomUUID(), "CPU", ChaosType.CPU_SPIKE,
                0.8, 60, WEB01, List.of("203.0.113.7")));
        assertThrows(ValidationException.class, () -> new ChaosScenario(UUID.randomUUID(), "CPU", ChaosType.CPU_SPIKE,
                1.5, 60, WEB01, null));
    }

    @Test
    void chaosRunCanEndOnlyOnce() {
        ChaosRun run = ChaosRun.started(UUID.randomUUID(), "c-91", "admin", T0);
        assertTrue(run.isActive());
        assertNull(run.stoppedAt());

        ChaosRun stopped = run.end(ChaosRunStatus.STOPPED, T0.plusSeconds(30));
        assertFalse(stopped.isActive());
        assertEquals(T0.plusSeconds(30), stopped.stoppedAt());

        assertThrows(ConflictException.class, () -> stopped.end(ChaosRunStatus.STOPPED, T0.plusSeconds(40)));
        assertThrows(ValidationException.class, () -> run.end(ChaosRunStatus.RUNNING, T0.plusSeconds(40)));
    }

    @Test
    void noSelfLinks() {
        assertThrows(ValidationException.class, () -> new TopologyLink(UUID.randomUUID(), WEB01, WEB01, LinkType.HTTP));
        TopologyLink link = new TopologyLink(UUID.randomUUID(), WEB01, UUID.randomUUID(), LinkType.DB);
        assertTrue(link.touches(WEB01));
    }

    @Test
    void processedRequestRecognisesTheSameAction() {
        ProcessedRequest isolated = new ProcessedRequest("inc-77-1", RemediationOperation.ISOLATE, "web-01",
                true, "web-01 isolated", UUID.randomUUID(), T0);
        assertTrue(isolated.sameActionAs(RemediationOperation.ISOLATE, "web-01"));
        assertFalse(isolated.sameActionAs(RemediationOperation.RESTART, "web-01"));
        assertFalse(isolated.sameActionAs(RemediationOperation.ISOLATE, "db-01"));

        assertThrows(ValidationException.class, () -> new ProcessedRequest(" ", RemediationOperation.ISOLATE,
                "web-01", true, "ok", UUID.randomUUID(), T0));
        assertThrows(ValidationException.class, () -> new ProcessedRequest("k".repeat(129),
                RemediationOperation.ISOLATE, "web-01", true, "ok", UUID.randomUUID(), T0));
    }

    @Test
    void probeResultNeedsMessageAndId() {
        assertFalse(new ProbeResult(false, "unknown server web-99", UUID.randomUUID()).success());

        assertThrows(ValidationException.class, () -> new ProbeResult(true, " ", UUID.randomUUID()));
        assertThrows(ValidationException.class, () -> new ProbeResult(true, "ok", null));
    }

    @Test
    void metricRanges() {
        new MetricSample("web-01", T0, 37.5, 61.2, 84.0, 0.004, 312, ServerStatus.UP);
        assertThrows(ValidationException.class,
                () -> new MetricSample("web-01", T0, 37.5, 61.2, 84.0, 4, 312, ServerStatus.UP));
    }
}
