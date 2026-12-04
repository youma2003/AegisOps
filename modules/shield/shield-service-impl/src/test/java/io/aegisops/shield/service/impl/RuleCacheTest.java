package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.RuleRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuleCacheTest {

    private static final RuleRequest DDOS =
            new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 500, 5, Severity.CRITICAL, AnomalyType.DDOS, true);

    /** The fixture's rule table, counting how often it is read. */
    private final AtomicInteger reads = new AtomicInteger();
    private final ShieldFixture f = new ShieldFixture();

    @Test
    void reads_comeFromMemory_untilTheTtl() {
        RuleCache cache = countingCache();
        f.ruleRows.save(rule());

        cache.all();
        cache.all();
        cache.all();
        assertThat(reads).hasValue(1);

        f.clock.advanceSeconds(31);
        cache.all();
        assertThat(reads).as("expired after 30 s").hasValue(2);
    }

    @Test
    void aChange_isSeenAtOnce() {
        f.shield.listRules();
        ThresholdRule created = f.shield.createRule(DDOS, "alice");

        assertThat(f.shield.listRules()).containsExactly(created);
        assertThat(f.shield.getRule(created.id())).isEqualTo(created);

        f.shield.deleteRule(created.id(), "alice");
        assertThat(f.shield.listRules()).isEmpty();
        assertThatThrownBy(() -> f.shield.getRule(created.id())).isInstanceOf(NotFoundException.class);
    }

    @Test
    void aChangeMadeElsewhere_isSeenAfterTheTtl() {
        f.shield.listRules();
        f.ruleRows.save(rule()); // another replica wrote it: this one was not told

        assertThat(f.shield.listRules()).isEmpty();
        f.clock.advanceSeconds(31);
        assertThat(f.shield.listRules()).hasSize(1);
    }

    private RuleCache countingCache() {
        return new RuleCache(new io.aegisops.shield.service.impl.crud.ThresholdRuleCrudService(f.ruleRows) {
            @Override
            public List<ThresholdRule> findAll() {
                reads.incrementAndGet();
                return super.findAll();
            }
        }, f.clock, java.time.Duration.ofSeconds(30));
    }

    private static ThresholdRule rule() {
        return new ThresholdRule(UUID.randomUUID(), Metric.CPU_PERCENT, Operator.GT, 90, 30, Severity.HIGH,
                AnomalyType.CPU_SATURATION, true);
    }
}
