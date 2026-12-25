package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.RuleRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class RuleServiceTest {

    private static final RuleRequest DDOS =
            new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 500, 5, Severity.CRITICAL, AnomalyType.DDOS, true);

    private final ShieldFixture f = new ShieldFixture();

    @Test
    void create_savesAuditsAndPushesTheEnabledRules() {
        ThresholdRule created = f.shield.createRule(DDOS, "alice");
        f.shield.createRule(new RuleRequest(Metric.CPU_PERCENT, Operator.GT, 90, 30, Severity.HIGH,
                AnomalyType.CPU_SATURATION, false), "alice");

        assertThat(f.shield.getRule(created.id())).isEqualTo(created);
        assertThat(f.shield.listRules()).hasSize(2);
        assertThat(f.auditRows.actions()).containsExactly(AuditActions.RULE_CREATED, AuditActions.RULE_CREATED);
        assertThat(f.auditRows.rows.get(0).actor()).isEqualTo("alice");
        assertThat(f.auditRows.rows.get(0).target()).isEqualTo(created.id().toString());
        assertThat(f.auditRows.rows.get(0).detailsJson()).contains("\"metric\": \"rps_per_ip\"", "\"value\": 500.0");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ThresholdRule>> pushed = ArgumentCaptor.forClass(List.class);
        verify(f.engineGateway, times(2)).syncRules(anyLong(), pushed.capture());
        assertThat(pushed.getValue()).containsExactly(created); // the disabled rule is not sent
    }

    @Test
    void engineVersions_alwaysGrow() {
        f.shield.createRule(DDOS, "alice");
        f.shield.createRule(DDOS, "alice"); // same millisecond (the test clock does not move)

        ArgumentCaptor<Long> versions = ArgumentCaptor.forClass(Long.class);
        verify(f.engineGateway, times(2)).syncRules(versions.capture(), any());
        assertThat(versions.getAllValues().get(1)).isGreaterThan(versions.getAllValues().get(0));
    }

    @Test
    void update_keepsTheId_andAudits() {
        ThresholdRule created = f.shield.createRule(DDOS, "alice");

        ThresholdRule updated = f.shield.updateRule(created.id(),
                new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 300, 5, Severity.CRITICAL, AnomalyType.DDOS, true),
                "bob");

        assertThat(updated.id()).isEqualTo(created.id());
        assertThat(f.shield.getRule(created.id()).value()).isEqualTo(300);
        assertThat(f.auditRows.last().action()).isEqualTo(AuditActions.RULE_UPDATED);
        assertThat(f.auditRows.last().actor()).isEqualTo("bob");
    }

    @Test
    void unknownRule_isNotFound_andNothingIsWritten() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> f.shield.getRule(unknown)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> f.shield.updateRule(unknown, DDOS, "bob")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> f.shield.deleteRule(unknown, "bob")).isInstanceOf(NotFoundException.class);

        assertThat(f.ruleRows.rows).isEmpty();
        assertThat(f.auditRows.rows).isEmpty();
        verify(f.engineGateway, never()).syncRules(anyLong(), any());
    }

    @Test
    void delete_removesAuditsAndPushesAnEmptySet() {
        ThresholdRule created = f.shield.createRule(DDOS, "alice");

        f.shield.deleteRule(created.id(), "alice");

        assertThat(f.shield.listRules()).isEmpty();
        assertThat(f.auditRows.last().action()).isEqualTo(AuditActions.RULE_DELETED);
        verify(f.engineGateway).syncRules(anyLong(), eq(List.of()));
    }

    @Test
    void invalidRequest_isRejected() {
        assertThatThrownBy(() -> f.shield.createRule(null, "alice")).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> f.shield.createRule(
                new RuleRequest(null, Operator.GT, 1, 5, Severity.LOW, AnomalyType.DDOS, true), "alice"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> f.shield.createRule(
                new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 1, 0, Severity.LOW, AnomalyType.DDOS, true), "alice"))
                .isInstanceOf(ValidationException.class);
        assertThat(f.ruleRows.rows).isEmpty();
    }

    @Test
    void windowLongerThanTheEngineAccepts_isRejected_onCreateAndUpdate() {
        ThresholdRule longest = f.shield.createRule(withWindow(3600), "alice");

        assertThatThrownBy(() -> f.shield.createRule(withWindow(3601), "alice"))
                .isInstanceOf(ValidationException.class).hasMessageContaining("windowS");
        assertThatThrownBy(() -> f.shield.updateRule(longest.id(), withWindow(3601), "alice"))
                .isInstanceOf(ValidationException.class).hasMessageContaining("windowS");

        assertThat(f.shield.listRules()).containsExactly(longest);
        verify(f.engineGateway, times(1)).syncRules(anyLong(), any());
    }

    private static RuleRequest withWindow(int windowS) {
        return new RuleRequest(Metric.CPU_PERCENT, Operator.GT, 90, windowS, Severity.HIGH,
                AnomalyType.CPU_SATURATION, true);
    }

    @Test
    void engineDown_doesNotUndoTheRule() {
        doThrow(new IllegalStateException("engine down")).when(f.engineGateway).syncRules(anyLong(), any());

        ThresholdRule created = f.shield.createRule(DDOS, "alice");

        assertThat(f.shield.getRule(created.id())).isEqualTo(created);
    }
}
