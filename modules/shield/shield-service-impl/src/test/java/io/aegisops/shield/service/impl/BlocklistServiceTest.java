package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.IpReputation;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import io.aegisops.shield.infra.event.FirewallPayload;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class BlocklistServiceTest {

    private final ShieldFixture f = new ShieldFixture();

    // ---- AI block ----

    @Test
    void aiBlock_savesAuditsPublishesAndSyncsTheEngine() {
        BlockedIp block = f.shield.blockIp("203.0.113.7", "web-01", "DDoS source", "inc-77", 60, "key-1");

        assertThat(block.source()).isEqualTo(BlockSource.AI);
        assertThat(block.expiresAt()).isEqualTo(ShieldFixture.T0.plusSeconds(3600));
        assertThat(f.blockRows.rows).containsKey(block.id());
        assertThat(f.processedRows.rows.get("key-1").resultId()).isEqualTo(block.id());

        assertThat(f.auditRows.actions()).containsExactly(AuditActions.BLOCK_IP);
        assertThat(f.auditRows.last().actor()).isEqualTo(AuditActions.AI_COMMANDER);
        assertThat(f.auditRows.last().target()).isEqualTo("203.0.113.7");

        ArgumentCaptor<FirewallPayload> event = ArgumentCaptor.forClass(FirewallPayload.class);
        verify(f.events).ipBlocked(event.capture(), anyString());
        assertThat(event.getValue().blockedBy()).isEqualTo("AI_COMMANDER");
        assertThat(event.getValue().incidentId()).isEqualTo("inc-77");

        verify(f.engineGateway).syncBlocklist(anyLong(), eq(List.of("203.0.113.7")));
    }

    @Test
    void aiBlock_sameKeyTwice_blocksOnce() {
        BlockedIp first = f.shield.blockIp("203.0.113.7", "web-01", "DDoS", "inc-77", 60, "key-1");
        BlockedIp again = f.shield.blockIp("203.0.113.7", "web-01", "DDoS", "inc-77", 60, "key-1");

        assertThat(again).isEqualTo(first);
        assertThat(f.blockRows.rows).hasSize(1);
        assertThat(f.auditRows.rows).hasSize(1);
        verify(f.events, times(1)).ipBlocked(any(), anyString());
    }

    @Test
    void aiBlock_keyUsedForUnblock_isAConflict() {
        f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", 0, "key-a");
        f.shield.unblockIp("203.0.113.7", "inc-1", "key-b");

        assertThatThrownBy(() -> f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", 0, "key-b"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void aiBlock_replayAfterTheBlockWasRemoved_isAConflict() {
        f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", 0, "key-a");
        f.shield.unblockIpManually("203.0.113.7", "alice");

        assertThatThrownBy(() -> f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", 0, "key-a"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void aiBlock_needsKeyIncidentAndValidIp() {
        assertThatThrownBy(() -> f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", 0, " "))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> f.shield.blockIp("203.0.113.7", null, "DDoS", null, 0, "key"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> f.shield.blockIp("not-an-ip", null, "DDoS", "inc-1", 0, "key"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", -5, "key"))
                .isInstanceOf(ValidationException.class);

        assertThat(f.blockRows.rows).isEmpty();
        assertThat(f.processedRows.rows).isEmpty();
        assertThat(f.auditRows.rows).isEmpty();
    }

    // ---- AI unblock ----

    @Test
    void aiUnblock_removesEveryServerBlock_oneEventEach_onceForTheSameKey() {
        f.shield.blockIpManually("203.0.113.7", "web-01", "scan", 0, "alice");
        f.shield.blockIpManually("203.0.113.7", "web-02", "scan", 0, "alice");

        f.shield.unblockIp("203.0.113.7", "inc-9", "key-u");
        f.shield.unblockIp("203.0.113.7", "inc-9", "key-u");

        assertThat(f.blockRows.rows).isEmpty();
        verify(f.events, times(2)).ipUnblocked(any(), anyString());
        assertThat(f.auditRows.actions()).containsExactly(AuditActions.BLOCK_IP, AuditActions.BLOCK_IP,
                AuditActions.UNBLOCK_IP);
    }

    @Test
    void unblock_ipNotBlocked_isNotFound() {
        assertThatThrownBy(() -> f.shield.unblockIp("203.0.113.7", "inc-9", "key-u"))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> f.shield.unblockIpManually("203.0.113.7", "alice"))
                .isInstanceOf(NotFoundException.class);
        assertThat(f.processedRows.rows).isEmpty();
    }

    // ---- manual ----

    @Test
    void manualBlock_sameIpAndServerWhileActive_returnsTheExistingBlock() {
        BlockedIp first = f.shield.blockIpManually("198.51.100.4", null, "scanner", 0, "alice");
        BlockedIp second = f.shield.blockIpManually("198.51.100.4", " ", "scanner again", 0, "bob");

        assertThat(second).isEqualTo(first);
        assertThat(first.serverId()).isNull();
        assertThat(f.blockRows.rows).hasSize(1);
        verify(f.events, times(1)).ipBlocked(any(), anyString());
    }

    @Test
    void manualBlock_writesTheActorAndJsonDetails() {
        f.shield.blockIpManually("198.51.100.4", "web-01", "port \"scan\"", 30, "alice");

        assertThat(f.auditRows.last().actor()).isEqualTo("alice");
        assertThat(f.auditRows.last().detailsJson())
                .startsWith("{\"serverId\": \"web-01\", \"reason\": \"port \\\"scan\\\"\", \"source\": \"MANUAL\"");
    }

    @Test
    void listActiveBlocks_hidesExpiredOnes_andPurgeDeletesThem() {
        f.shield.blockIpManually("198.51.100.1", null, "short", 1, "alice");
        f.shield.blockIpManually("198.51.100.2", null, "permanent", 0, "alice");
        f.clock.advanceSeconds(120);

        assertThat(f.shield.listActiveBlocks()).extracting(BlockedIp::ip).containsExactly("198.51.100.2");
        assertThat(f.blocklist.purgeExpired()).isEqualTo(1);
        assertThat(f.blockRows.rows).hasSize(1);
        assertThat(f.auditRows.actions()).endsWith(AuditActions.BLOCKS_EXPIRED);
        assertThat(f.auditRows.last().detailsJson()).contains("198.51.100.1");
        verify(f.events).ipUnblocked(argThat(p -> p.ip().equals("198.51.100.1")), anyString());
        assertThat(f.blocklist.purgeExpired()).isZero();
        verify(f.events, times(1)).ipUnblocked(any(), anyString());
    }

    @Test
    void purge_ipBlockedAgain_deletesTheOldBlockButSendsNoUnblock() {
        f.shield.blockIpManually("198.51.100.1", "web-01", "first", 1, "alice");
        f.shield.blockIpManually("198.51.100.2", "web-01", "first", 1, "alice");
        f.clock.advanceSeconds(70);
        f.shield.blockIpManually("198.51.100.1", "web-01", "same server", 0, "alice");
        f.shield.blockIpManually("198.51.100.2", null, "every server", 0, "alice");

        assertThat(f.blocklist.purgeExpired()).isEqualTo(2);

        assertThat(f.shield.listActiveBlocks()).hasSize(2);
        verify(f.events, never()).ipUnblocked(any(), anyString());
    }

    @Test
    void purge_ipBlockedOnAnotherServerOnly_stillSendsTheUnblock() {
        f.shield.blockIpManually("198.51.100.1", "web-01", "short", 1, "alice");
        f.shield.blockIpManually("198.51.100.1", "web-02", "permanent", 0, "alice");
        f.clock.advanceSeconds(70);

        assertThat(f.blocklist.purgeExpired()).isEqualTo(1);

        verify(f.events, times(1)).ipUnblocked(argThat(p -> "web-01".equals(p.serverId())), anyString());
    }

    // ---- reputation ----

    @Test
    void reputation_blockedAndAnomaliesOfTheLast24h() {
        f.anomalies.record(anomaly("an-old", "203.0.113.7"));
        f.clock.advanceSeconds(25 * 3600);
        f.anomalies.record(anomaly("an-1", "203.0.113.7"));
        f.anomalies.record(anomaly("an-2", "198.51.100.1"));
        f.shield.blockIp("203.0.113.7", null, "DDoS", "inc-1", 0, "key");

        assertThat(f.shield.getIpReputation("203.0.113.7")).isEqualTo(new IpReputation("203.0.113.7", true, 1));
        assertThat(f.shield.getIpReputation("192.0.2.1")).isEqualTo(new IpReputation("192.0.2.1", false, 0));
    }

    // ---- outside systems down ----

    @Test
    void engineOrKafkaDown_doesNotUndoTheBlock() {
        doThrow(new IllegalStateException("engine down")).when(f.engineGateway).syncBlocklist(anyLong(), any());
        doThrow(new IllegalStateException("kafka down")).when(f.events).ipBlocked(any(), anyString());

        BlockedIp block = f.shield.blockIpManually("198.51.100.9", null, "scan", 0, "alice");

        assertThat(f.blockRows.rows).containsKey(block.id());
        verify(f.engineGateway, never()).syncRules(anyLong(), any());
    }

    private CriticalAnomalyPayload anomaly(String id, String suspectIp) {
        return new CriticalAnomalyPayload(id, "web-01", AnomalyType.DDOS, Severity.CRITICAL, f.clock.instant(),
                "rule-1", "rps_per_ip", 900, 500, 5, List.of(suspectIp));
    }
}
