package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.ChaosRunRepository;
import io.aegisops.telemetry.infra.ChaosRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The only owner of {@link ChaosRunRepository}: add, update, remove and read {@link ChaosRun}s
 * (one row per execution of a scenario; finished runs are kept as history).
 *
 * <p>No business logic here: calling the probe, publishing events and choosing when a run ends belong to
 * ChaosService. This class only guards its own table: at most one RUNNING run per scenario and per probe handle,
 * reported as {@link ChaosRun#ALREADY_RUNNING} (409). Owns the transaction boundary.
 *
 * <p>"No active run" is a normal answer here, not an error: the {@code findActive…} methods return an Optional
 * (StopChaos is naturally idempotent: nothing running = nothing to do).
 */
@Service
@Transactional
public class ChaosRunCrudService {

    private final ChaosRunRepository repository;

    public ChaosRunCrudService(ChaosRunRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<ChaosRun> findAll() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public ChaosRun getById(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("ChaosRun", id));
    }

    /** Every run of this scenario (history), active or not. */
    @Transactional(readOnly = true)
    public List<ChaosRun> findByScenarioId(UUID scenarioId) {
        return repository.findByScenarioId(scenarioId);
    }

    @Transactional(readOnly = true)
    public Optional<ChaosRun> findActiveByScenarioId(UUID scenarioId) {
        return repository.findActiveByScenarioId(scenarioId);
    }

    @Transactional(readOnly = true)
    public Optional<ChaosRun> findActiveByChaosId(String chaosId) {
        return repository.findActiveByChaosId(chaosId);
    }

    /**
     * Stores a new run. Its id must be unused; if it is RUNNING, its scenario and its probe handle must not
     * already have a RUNNING run.
     *
     * <p>Ending an old run and adding a new one in the same transaction works: the {@code findActive…} checks are
     * queries, and Hibernate flushes the pending UPDATE of the old run before running them, so the database sees
     * the old run as ended before the new INSERT.
     */
    public ChaosRun add(ChaosRun run) {
        if (repository.findById(run.id()).isPresent()) {
            throw new ConflictException("ChaosRun " + run.id() + " already exists");
        }
        if (run.isActive()) {
            if (repository.findActiveByScenarioId(run.scenarioId()).isPresent()) {
                throw new ConflictException(ChaosRun.ALREADY_RUNNING,
                        "Scenario " + run.scenarioId() + " already has a RUNNING chaos");
            }
            if (repository.findActiveByChaosId(run.chaosId()).isPresent()) {
                throw new ConflictException(ChaosRun.ALREADY_RUNNING,
                        "Chaos " + run.chaosId() + " is already RUNNING");
            }
        }
        return repository.save(run);
    }

    /** Replaces an existing run (same id), e.g. the result of {@link ChaosRun#end}. */
    public ChaosRun update(ChaosRun run) {
        getById(run.id());
        return repository.save(run);
    }

    public void remove(UUID id) {
        getById(id);
        repository.deleteById(id);
    }
}
