package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.EngineStats;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** The read-only facade methods added for the dashboard: anomaly history, audit search, engine stats. */
class ShieldQueriesTest {

    private final ShieldFixture f = new ShieldFixture();

    @Test
    void anomalyHistory_includesClosedOnes_blankServerMeansAll() {
        AnomalyRecord open = f.anomalyRows.save(anomaly("an-1", "web-01", 0));
        AnomalyRecord closed = f.anomalyRows.save(anomaly("an-2", "web-01", 60).resolve(ShieldFixture.T0.plusSeconds(90)));
        AnomalyRecord other = f.anomalyRows.save(anomaly("an-3", "db-01", 120));

        assertThat(f.shield.listAnomalies("web-01", null, PageQuery.first(10)).items()).containsExactly(closed, open);
        assertThat(f.shield.listAnomalies(" ", null, PageQuery.first(10)).items()).containsExactly(other, closed, open);
        assertThat(f.shield.listAnomalies(null, ShieldFixture.T0.plusSeconds(60), PageQuery.first(10)).items())
                .containsExactly(other, closed);
        PageResult<AnomalyRecord> page2 = f.shield.listAnomalies(null, null, new PageQuery(1, 2));
        assertThat(page2.items()).containsExactly(open);
        assertThat(page2.totalItems()).isEqualTo(3);
    }

    @Test
    void auditSearch_filtersByActorAndAction_blankMeansAny() {
        f.audit.record("alice", AuditActions.LOGIN, "alice", null);
        f.clock.advanceSeconds(1);
        f.audit.record("alice", AuditActions.BLOCK_IP, "203.0.113.7", null);
        f.clock.advanceSeconds(1);
        f.audit.record("bob", AuditActions.BLOCK_IP, "203.0.113.8", null);

        assertThat(f.shield.searchAuditEntries("alice", "", PageQuery.first(10)).items())
                .extracting(AuditEntry::action).containsExactly(AuditActions.BLOCK_IP, AuditActions.LOGIN);
        assertThat(f.shield.searchAuditEntries(null, AuditActions.BLOCK_IP, PageQuery.first(10)).items())
                .extracting(AuditEntry::actor).containsExactly("bob", "alice");
        assertThat(f.shield.searchAuditEntries(" alice ", "BLOCK_IP", PageQuery.first(10)).totalItems()).isEqualTo(1);
    }

    @Test
    void engineStats_passThrough() {
        when(f.engineGateway.stats()).thenReturn(new EngineStats(2400, 3, 17));

        assertThat(f.shield.getEngineStats()).isEqualTo(new EngineStats(2400, 3, 17));
    }

    @Test
    void engineStats_engineDownIs503() {
        when(f.engineGateway.stats()).thenThrow(new IllegalStateException("UNAVAILABLE"));

        assertThatThrownBy(() -> f.shield.getEngineStats())
                .isInstanceOfSatisfying(AegisException.class, e -> {
                    assertThat(e.type()).isEqualTo(EngineSyncService.ENGINE_UNAVAILABLE);
                    assertThat(e.type().httpStatus()).isEqualTo(503);
                });
    }

    private static AnomalyRecord anomaly(String anomalyId, String server, int secondsAfterT0) {
        return new AnomalyRecord(UUID.randomUUID(), anomalyId, server, AnomalyType.DDOS, Severity.CRITICAL, 812.5, 500,
                List.of(), ShieldFixture.T0.plusSeconds(secondsAfterT0), null);
    }
}
