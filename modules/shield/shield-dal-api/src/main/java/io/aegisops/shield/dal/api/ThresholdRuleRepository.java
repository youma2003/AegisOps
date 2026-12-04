package io.aegisops.shield.dal.api;

import io.aegisops.shield.infra.ThresholdRule;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the detection rules (table threshold_rule).
 * Implemented by shield-dal-jpa; used only by the rule service in shield-service-impl.
 */
public interface ThresholdRuleRepository {

    /** Inserts a new rule, or updates it if a rule with the same id already exists. Returns what was saved. */
    ThresholdRule save(ThresholdRule rule);

    /** The rule with this id, or an empty Optional if there is none. */
    Optional<ThresholdRule> findById(UUID id);

    List<ThresholdRule> findAll();

    /** Deletes the rule. Does nothing if it does not exist. */
    void deleteById(UUID id);
}
