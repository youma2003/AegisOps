package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.dal.api.ThresholdRuleRepository;
import io.aegisops.shield.infra.ThresholdRule;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The "plug": implements the shield-dal-api socket with JPA.
 * Takes and returns {@link ThresholdRule} records; entities never leave this package.
 */
@Repository
public class JpaThresholdRuleRepository implements ThresholdRuleRepository {

    private final ThresholdRuleJpaRepository jpa;

    public JpaThresholdRuleRepository(ThresholdRuleJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    @Transactional
    public ThresholdRule save(ThresholdRule rule) {
        // Existing row: update it in place (keeps created_at, bumps version). New id: insert.
        ThresholdRuleEntity entity = jpa.findById(rule.id())
                .map(existing -> {
                    existing.copyFrom(rule);
                    return existing;
                })
                .orElseGet(() -> ThresholdRuleEntity.newFrom(rule));
        return jpa.save(entity).toRecord();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ThresholdRule> findById(UUID id) {
        return jpa.findById(id).map(ThresholdRuleEntity::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ThresholdRule> findAll() {
        return jpa.findAll().stream().map(ThresholdRuleEntity::toRecord).toList();
    }

    @Override
    @Transactional
    public void deleteById(UUID id) {
        jpa.deleteById(id);
    }
}
