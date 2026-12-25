package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.Checks;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import io.aegisops.shield.service.impl.crud.ThresholdRuleCrudService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Detection rules: every change is written to the audit trail in the same transaction, then pushed to the engine
 * once it has committed. Reads come from {@link RuleCache}.
 */
@Service
public class RuleService {

    private final ThresholdRuleCrudService rules;
    private final AuditEntryCrudService audit;
    private final EngineSyncService engine;
    private final RuleCache cache;

    public RuleService(ThresholdRuleCrudService rules, AuditEntryCrudService audit, EngineSyncService engine,
                       RuleCache cache) {
        this.rules = rules;
        this.audit = audit;
        this.engine = engine;
        this.cache = cache;
    }

    public List<ThresholdRule> list() {
        return cache.all();
    }

    /** @throws io.aegisops.core.infra.error.NotFoundException if there is no such rule */
    public ThresholdRule get(UUID id) {
        return cache.get(id);
    }

    @Transactional
    public ThresholdRule create(RuleRequest request, String actor) {
        ThresholdRule saved = rules.save(toRule(UUID.randomUUID(), request));
        audit.record(actor, AuditActions.RULE_CREATED, saved.id().toString(), details(saved));
        cache.invalidate();
        engine.rulesChanged();
        return saved;
    }

    /** @throws io.aegisops.core.infra.error.NotFoundException if there is no such rule */
    @Transactional
    public ThresholdRule update(UUID id, RuleRequest request, String actor) {
        rules.get(id);
        ThresholdRule saved = rules.save(toRule(id, request));
        audit.record(actor, AuditActions.RULE_UPDATED, id.toString(), details(saved));
        cache.invalidate();
        engine.rulesChanged();
        return saved;
    }

    /** @throws io.aegisops.core.infra.error.NotFoundException if there is no such rule */
    @Transactional
    public void delete(UUID id, String actor) {
        ThresholdRule deleted = rules.get(id);
        rules.delete(id);
        audit.record(actor, AuditActions.RULE_DELETED, id.toString(), details(deleted));
        cache.invalidate();
        engine.rulesChanged();
    }

    /** The record's constructor checks every field (ValidationException, 400). */
    private static ThresholdRule toRule(UUID id, RuleRequest r) {
        Checks.notNull(r, "rule");
        // Checked here, not in the record: a rule stored before this limit must stay readable, to be corrected.
        Checks.isTrue(r.windowS() <= ThresholdRule.MAX_WINDOW_S,
                "windowS must be at most " + ThresholdRule.MAX_WINDOW_S + " seconds");
        return new ThresholdRule(id, r.metric(), r.operator(), r.value(), r.windowS(), r.severity(),
                r.anomalyType(), r.enabled());
    }

    private static String details(ThresholdRule r) {
        return AuditDetails.with("metric", r.metric().wire())
                .and("operator", r.operator().name())
                .and("value", r.value())
                .and("windowS", r.windowS())
                .and("severity", r.severity().name())
                .and("anomalyType", r.anomalyType().name())
                .and("enabled", r.enabled())
                .json();
    }
}
