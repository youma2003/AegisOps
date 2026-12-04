package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyServiceTest {

    private final ShieldFixture f = new ShieldFixture();

    @Test
    void record_isIdempotent() {
        AnomalyRecord first = f.shield.recordAnomaly(event("an-5521", "web-01", ShieldFixture.T0));
        AnomalyRecord again = f.shield.recordAnomaly(event("an-5521", "web-01", ShieldFixture.T0));

        assertThat(again).isEqualTo(first);
        assertThat(f.anomalyRows.rows).hasSize(1);
        assertThat(f.auditRows.actions()).containsExactly(AuditActions.ANOMALY_DETECTED);
        assertThat(first.suspectIps()).containsExactly("203.0.113.7", "203.0.113.8");
    }

    @Test
    void listActiveAnomalies_newestFirst_untilResolved() {
        f.shield.recordAnomaly(event("an-1", "web-01", ShieldFixture.T0));
        f.shield.recordAnomaly(event("an-2", "web-01", ShieldFixture.T0.plusSeconds(10)));
        f.shield.recordAnomaly(event("an-3", "db-01", ShieldFixture.T0));

        assertThat(f.shield.listActiveAnomalies("web-01")).extracting(AnomalyRecord::anomalyId)
                .containsExactly("an-2", "an-1");

        assertThat(f.shield.resolveAnomaly("an-2", ShieldFixture.T0.plusSeconds(60))).isPresent();

        assertThat(f.shield.listActiveAnomalies("web-01")).extracting(AnomalyRecord::anomalyId).containsExactly("an-1");
        assertThat(f.auditRows.last().action()).isEqualTo(AuditActions.ANOMALY_RESOLVED);
    }

    @Test
    void resolve_unknownOrAlreadyClosed_doesNothing() {
        f.shield.recordAnomaly(event("an-1", "web-01", ShieldFixture.T0));
        f.shield.resolveAnomaly("an-1", ShieldFixture.T0.plusSeconds(5));
        int auditLines = f.auditRows.rows.size();

        assertThat(f.shield.resolveAnomaly("an-1", ShieldFixture.T0.plusSeconds(9))).isEmpty();
        assertThat(f.shield.resolveAnomaly("an-unknown", ShieldFixture.T0)).isEmpty();
        assertThat(f.auditRows.rows).hasSize(auditLines);
    }

    @Test
    void resolve_withAClockBehindTheDetection_closesAtTheDetectionTime() {
        f.shield.recordAnomaly(event("an-1", "web-01", ShieldFixture.T0));

        AnomalyRecord closed = f.shield.resolveAnomaly("an-1", ShieldFixture.T0.minusSeconds(2)).orElseThrow();

        assertThat(closed.resolvedAt()).isEqualTo(ShieldFixture.T0);
    }

    @Test
    void auditTrail_newestFirst() {
        f.shield.recordAnomaly(event("an-1", "web-01", ShieldFixture.T0));
        f.clock.advanceSeconds(1);
        f.shield.recordAnomaly(event("an-2", "web-01", ShieldFixture.T0));

        assertThat(f.shield.listAuditEntries(10)).extracting(AuditEntry::target).containsExactly("an-2", "an-1");
        assertThat(f.shield.listAuditEntries(1)).hasSize(1);
    }

    private static CriticalAnomalyPayload event(String anomalyId, String serverId, Instant at) {
        return new CriticalAnomalyPayload(anomalyId, serverId, AnomalyType.DDOS, Severity.CRITICAL, at, "rule-1",
                "rps_per_ip", 912, 500, 5, List.of("203.0.113.7", "203.0.113.8"));
    }
}
