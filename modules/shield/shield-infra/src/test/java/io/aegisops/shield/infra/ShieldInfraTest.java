package io.aegisops.shield.infra;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.shield.infra.event.FirewallPayload;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShieldInfraTest {

    private static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z");

    @Test
    void ruleBreach() {
        ThresholdRule rpsPerIp = new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT, 500, 5,
                Severity.CRITICAL, AnomalyType.DDOS, true);
        assertTrue(rpsPerIp.isBreachedBy(812));
        assertFalse(rpsPerIp.isBreachedBy(500));

        ThresholdRule disabled = new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT, 500, 5,
                Severity.CRITICAL, AnomalyType.DDOS, false);
        assertFalse(disabled.isBreachedBy(812));

        assertThrows(ValidationException.class, () -> new ThresholdRule(UUID.randomUUID(), Metric.CPU_PERCENT,
                Operator.GT, 90, 0, Severity.HIGH, AnomalyType.CPU_SATURATION, true));
    }

    @Test
    void metricWireNames() {
        assertEquals(Metric.RPS_PER_IP, Metric.fromWire("rps_per_ip"));
        assertEquals("mem_slope", Metric.MEM_SLOPE.wire());
        assertThrows(ValidationException.class, () -> Metric.fromWire("disk"));
    }

    @Test
    void blockExpiry() {
        BlockedIp oneHour = BlockedIp.of("203.0.113.7", "web-01", "DDoS source", BlockSource.AI, "inc-77", T0, 60);
        assertTrue(oneHour.isActive(T0.plusSeconds(59 * 60)));
        assertFalse(oneHour.isActive(T0.plusSeconds(60 * 60)));

        BlockedIp forever = BlockedIp.of("203.0.113.8", null, "manual", BlockSource.MANUAL, null, T0, 0);
        assertTrue(forever.isPermanent());
        assertTrue(forever.isActive(T0.plusSeconds(10_000_000)));
    }

    @Test
    void blockRules() {
        assertThrows(ValidationException.class,
                () -> BlockedIp.of("999.1.1.1", "web-01", "x", BlockSource.MANUAL, null, T0, 0));
        assertThrows(ValidationException.class,
                () -> BlockedIp.of("203.0.113.7", "web-01", "x", BlockSource.AI, null, T0, 0));
    }

    @Test
    void firewallEventFromBlock() {
        BlockedIp block = BlockedIp.of("203.0.113.7", "web-01", "DDoS source (incident inc-77)", BlockSource.AI, "inc-77", T0, 60);
        FirewallPayload p = FirewallPayload.of(block);
        assertEquals("web-01", p.serverId());
        assertEquals("AI_COMMANDER", p.blockedBy());
        assertEquals(T0.plusSeconds(3600), p.expiresAt());
    }

    @Test
    void anomalyStaysActiveUntilResolved() {
        AnomalyRecord open = new AnomalyRecord(UUID.randomUUID(), "an-5521", "web-01", AnomalyType.DDOS,
                Severity.CRITICAL, 812, 500, List.of("203.0.113.7"), T0, null);
        assertTrue(open.isActive());

        AnomalyRecord closed = open.resolve(T0.plusSeconds(120));
        assertFalse(closed.isActive());
        assertThrows(ValidationException.class, () -> open.resolve(T0.minusSeconds(1)));
    }

    @Test
    void userHidesPasswordHash() {
        AppUser u = new AppUser(UUID.randomUUID(), "admin", "$2a$10$abcdefghijklmnopqrstuv", true, Set.of(Role.ADMIN));
        assertFalse(u.toString().contains("$2a$"));
        assertTrue(u.hasRole(Role.ADMIN));
        assertThrows(ValidationException.class,
                () -> new AppUser(UUID.randomUUID(), "admin", "plain-password", true, Set.of(Role.ADMIN)));
    }
}
