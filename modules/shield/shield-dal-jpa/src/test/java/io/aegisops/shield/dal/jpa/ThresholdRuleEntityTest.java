package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Mapping only, no database: record → entity → record gives back the same rule. */
class ThresholdRuleEntityTest {

    private static final ThresholdRule DDOS = new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT,
            500, 5, Severity.CRITICAL, AnomalyType.DDOS, true);

    @Test
    void roundTrip() {
        assertEquals(DDOS, ThresholdRuleEntity.newFrom(DDOS).toRecord());
    }

    @Test
    void copyFromKeepsTheId() {
        ThresholdRuleEntity entity = ThresholdRuleEntity.newFrom(DDOS);
        ThresholdRule stricter = new ThresholdRule(UUID.randomUUID(), Metric.RPS_PER_IP, Operator.GT,
                300, 5, Severity.CRITICAL, AnomalyType.DDOS, false);

        entity.copyFrom(stricter);

        ThresholdRule saved = entity.toRecord();
        assertEquals(DDOS.id(), saved.id());
        assertEquals(300, saved.value());
        assertEquals(false, saved.enabled());
    }
}
