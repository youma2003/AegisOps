package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.ChaosScenarioRepository;
import io.aegisops.telemetry.infra.ChaosScenario;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * The only owner of {@link ChaosScenarioRepository}: add, update, remove and read {@link ChaosScenario}s
 * (the chaos catalogue).
 *
 * <p>No business logic here. Checking that the target server exists, or refusing to edit a scenario while it
 * runs, is the business service's job. Owns the transaction boundary.
 */
@Service
@Transactional
public class ChaosScenarioCrudService {

    private final ChaosScenarioRepository repository;

    public ChaosScenarioCrudService(ChaosScenarioRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<ChaosScenario> findAll() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public ChaosScenario getById(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("ChaosScenario", id));
    }

    @Transactional(readOnly = true)
    public ChaosScenario getByName(String name) {
        return repository.findByName(name).orElseThrow(() -> new NotFoundException("ChaosScenario", name));
    }

    /** Every scenario that targets this server; empty list when none. */
    @Transactional(readOnly = true)
    public List<ChaosScenario> findByTargetServerId(UUID serverId) {
        return repository.findByTargetServerId(serverId);
    }

    /** Stores a new scenario. Its id and its name must both be unused. */
    public ChaosScenario add(ChaosScenario scenario) {
        if (repository.findById(scenario.id()).isPresent()) {
            throw new ConflictException("ChaosScenario " + scenario.id() + " already exists");
        }
        if (repository.existsByName(scenario.name())) {
            throw new ConflictException("ChaosScenario " + scenario.name() + " already exists");
        }
        return repository.save(scenario);
    }

    /** Replaces an existing scenario (same id). A new name must not be used by another scenario. */
    public ChaosScenario update(ChaosScenario scenario) {
        ChaosScenario existing = getById(scenario.id());
        boolean renamed = !existing.name().equals(scenario.name());
        if (renamed && repository.existsByName(scenario.name())) {
            throw new ConflictException("ChaosScenario " + scenario.name() + " already exists");
        }
        return repository.save(scenario);
    }

    /**
     * Removes the scenario. The database refuses while runs still point to it (ON DELETE RESTRICT):
     * the business service decides what happens to that history first.
     */
    public void remove(UUID id) {
        getById(id);
        repository.deleteById(id);
    }
}
