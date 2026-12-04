package io.aegisops.shield.service.impl.crud;

import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.shield.dal.api.ThresholdRuleRepository;
import io.aegisops.shield.infra.ThresholdRule;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** The only owner of {@link ThresholdRuleRepository}. Turns "absent" into {@link NotFoundException}. */
@Service
public class ThresholdRuleCrudService {

    private final ThresholdRuleRepository repository;

    public ThresholdRuleCrudService(ThresholdRuleRepository repository) {
        this.repository = repository;
    }

    public List<ThresholdRule> findAll() {
        return repository.findAll();
    }

    /** The rules the engine must apply, in a stable order (by id). */
    public List<ThresholdRule> findEnabled() {
        return repository.findAll().stream()
                .filter(ThresholdRule::enabled)
                .sorted(Comparator.comparing(ThresholdRule::id))
                .toList();
    }

    public ThresholdRule get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Rule", id));
    }

    public ThresholdRule save(ThresholdRule rule) {
        return repository.save(rule);
    }

    /** @throws NotFoundException if there is no such rule */
    public void delete(UUID id) {
        get(id);
        repository.deleteById(id);
    }
}
