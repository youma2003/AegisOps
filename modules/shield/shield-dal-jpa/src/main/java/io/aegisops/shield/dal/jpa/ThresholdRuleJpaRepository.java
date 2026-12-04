package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Spring Data writes the implementation (save, findById, findAll, deleteById, ...) when the app starts.
 * Works with entities; only {@link JpaThresholdRuleRepository} uses it.
 */
public interface ThresholdRuleJpaRepository extends JpaRepository<ThresholdRuleEntity, UUID> {
}
