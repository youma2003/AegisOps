package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.ChaosRun;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link ChaosRun}s, one row per execution of a scenario (table {@code chaos_run}).
 * Owned by ChaosRunCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Never throws "not found": it returns an empty Optional and the CRUD service decides.
 * A scenario has at most one RUNNING run at a time; finished runs are kept as history.
 */
public interface ChaosRunRepository {

    /** Every run, active or not; empty list when there are none. */
    List<ChaosRun> findAll();

    /** By database id. */
    Optional<ChaosRun> findById(UUID id);

    /** Every run of this scenario (history), active or not; empty list when none. */
    List<ChaosRun> findByScenarioId(UUID scenarioId);

    /** The RUNNING run of this scenario, if any. */
    Optional<ChaosRun> findActiveByScenarioId(UUID scenarioId);

    /** The RUNNING run with this probe handle (e.g. {@code c-91}), if any. Handles are unique only among active runs. */
    Optional<ChaosRun> findActiveByChaosId(String chaosId);

    /** Inserts a new run or updates an existing one (same id), e.g. when it ends; returns what was stored. */
    ChaosRun save(ChaosRun run);

    /** Removes the run; does nothing if the id is unknown. */
    void deleteById(UUID id);
}