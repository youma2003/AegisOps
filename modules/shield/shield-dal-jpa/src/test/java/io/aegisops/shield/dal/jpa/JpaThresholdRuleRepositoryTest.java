package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** JpaThresholdRuleRepository against PostgreSQL (V1__init.sql). */
class JpaThresholdRuleRepositoryTest extends PostgresJpaTest {

    @Autowired
    JpaThresholdRuleRepository repository;

    @Test
    void saveThenFindById_returnsSameRule() {
        ThresholdRule rule = ddos(500);

        repository.save(rule);
        flushAndClear();

        assertThat(repository.findById(rule.id())).contains(rule);
    }

    @Test
    void saveAgain_updatesSameRow_keepsCreatedAt_bumpsVersion() {
        ThresholdRule rule = ddos(500);
        repository.save(rule);
        flushAndClear();
        Instant createdAt = column("threshold_rule", rule.id(), "created_at", Instant.class);

        ThresholdRule stricter = new ThresholdRule(rule.id(), Metric.RPS_PER_IP, Operator.GT, 300, 5,
                Severity.CRITICAL, AnomalyType.DDOS, false);
        repository.save(stricter);
        flushAndClear();

        assertThat(repository.findById(rule.id())).contains(stricter);
        assertThat(repository.findAll()).hasSize(1);
        assertThat(column("threshold_rule", rule.id(), "created_at", Instant.class)).isEqualTo(createdAt);
        assertThat(column("threshold_rule", rule.id(), "version", Long.class)).isEqualTo(1L);
    }

    @Test
    void deleteById_removesTheRule_andIgnoresUnknownIds() {
        ThresholdRule rule = ddos(500);
        repository.save(rule);
        flushAndClear();

        repository.deleteById(rule.id());
        repository.deleteById(UUID.randomUUID());
        flushAndClear();

        assertThat(repository.findById(rule.id())).isEmpty();
        assertThat(repository.findAll()).isEmpty();
    }

    private static ThresholdRule ddos(double value) {
        return new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT, value, 5,
                Severity.CRITICAL, AnomalyType.DDOS, true);
    }
}
