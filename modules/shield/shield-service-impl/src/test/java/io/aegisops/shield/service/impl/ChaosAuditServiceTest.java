package io.aegisops.shield.service.impl;

import io.aegisops.shield.infra.event.ChaosEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChaosAuditServiceTest {

    private final ShieldFixture f = new ShieldFixture();

    @Test
    void startAndStop_areTwoAuditLines_aReplayAddsNone() {
        ChaosEvent started = event("e-1", ChaosEvent.Phase.INJECTED);

        assertThat(f.shield.recordChaos(started)).isTrue();
        assertThat(f.shield.recordChaos(started)).isFalse();
        assertThat(f.shield.recordChaos(event("e-2", ChaosEvent.Phase.STOPPED))).isTrue();

        assertThat(f.auditRows.actions()).containsExactly(AuditActions.CHAOS_INJECTED, AuditActions.CHAOS_STOPPED);
        assertThat(f.auditRows.rows.getFirst()).satisfies(line -> {
            assertThat(line.actor()).isEqualTo(AuditActions.SYSTEM);
            assertThat(line.target()).isEqualTo("web-01");
            assertThat(line.detailsJson()).contains("\"type\": \"DDOS_FLOOD\"", "\"startedBy\": \"admin\"");
        });
    }

    private static ChaosEvent event(String eventId, ChaosEvent.Phase phase) {
        return new ChaosEvent(eventId, phase, "c-91", "sc-ddos-web01", "web-01", "DDOS_FLOOD", 0.8,
                List.of("203.0.113.7"), "admin");
    }
}
