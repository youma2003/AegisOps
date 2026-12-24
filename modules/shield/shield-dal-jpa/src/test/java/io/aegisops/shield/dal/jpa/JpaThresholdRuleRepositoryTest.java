package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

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
        deleteAllRules();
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
        deleteAllRules();
        ThresholdRule rule = ddos(500);
        repository.save(rule);
        flushAndClear();

        repository.deleteById(rule.id());
        repository.deleteById(UUID.randomUUID());
        flushAndClear();

        assertThat(repository.findById(rule.id())).isEmpty();
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void aNewDatabase_hasTheDefaultRules() {
        assertThat(repository.findAll()).extracting(ThresholdRule::metric, ThresholdRule::value,
                        ThresholdRule::windowS, ThresholdRule::severity, ThresholdRule::anomalyType, ThresholdRule::enabled)
                .containsExactlyInAnyOrder(
                        tuple(Metric.RPS_PER_IP, 500.0, 5, Severity.CRITICAL, AnomalyType.DDOS, true),
                        tuple(Metric.CPU_PERCENT, 80.0, 30, Severity.HIGH, AnomalyType.CPU_SATURATION, true),
                        tuple(Metric.MEM_SLOPE, 10.0, 60, Severity.HIGH, AnomalyType.MEMORY_LEAK, true),
                        tuple(Metric.LATENCY_MS, 500.0, 30, Severity.HIGH, AnomalyType.LATENCY_DEGRADATION, true));
    }

    @Test
    void theDefaultRulesMigration_leavesADatabaseThatAlreadyHasRulesAlone() throws IOException {
        deleteAllRules();
        ThresholdRule mine = ddos(300);
        repository.save(mine);
        flushAndClear();

        em.getEntityManager().createNativeQuery(new ClassPathResource("db/migration/V5__default_detection_rules.sql")
                .getContentAsString(StandardCharsets.UTF_8)).executeUpdate();
        flushAndClear();

        assertThat(repository.findAll()).containsExactly(mine);
    }

    /** Removes the default rules (V5); rolled back with the test. */
    private void deleteAllRules() {
        em.getEntityManager().createNativeQuery("DELETE FROM threshold_rule").executeUpdate();
    }

    private static ThresholdRule ddos(double value) {
        return new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT, value, 5,
                Severity.CRITICAL, AnomalyType.DDOS, true);
    }
}
