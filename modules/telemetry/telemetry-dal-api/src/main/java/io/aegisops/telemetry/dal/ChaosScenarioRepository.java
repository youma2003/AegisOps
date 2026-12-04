package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.ChaosScenario;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link ChaosScenario}s, the chaos catalogue (table {@code chaos_scenario}).
 * Owned by ChaosScenarioCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Never throws "not found": it returns an empty Optional and the CRUD service decides.
 */
public interface ChaosScenarioRepository {

    /** Every scenario; empty list when there are none. */
    List<ChaosScenario> findAll();

    /** By database id. */
    Optional<ChaosScenario> findById(UUID id);

    /** By name, e.g. {@code "DDoS on web-01"} (names are unique). */
    Optional<ChaosScenario> findByName(String name);

    /** True if a scenario already uses this name. */
    boolean existsByName(String name);

    /** Every scenario that targets this server; empty list when none. */
    List<ChaosScenario> findByTargetServerId(UUID serverId);

    /** Inserts a new scenario or updates an existing one (same id); returns what was stored. */
    ChaosScenario save(ChaosScenario scenario);

    /** Removes the scenario; does nothing if the id is unknown. */
    void deleteById(UUID id);
}