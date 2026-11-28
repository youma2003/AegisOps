package io.aegisops.commander.dal;

import io.aegisops.commander.infra.Runbook;

import java.util.List;
import java.util.Optional;

/**
 * Storage of {@link Runbook}s (table {@code runbook}). Owned by RunbookCrudService.
 *
 * <p>Only the runbook text lives here. Its chunks and embeddings (table {@code runbook_chunk}, pgvector) are
 * the vector store's job, added with the RAG in W5–W8.
 * Never throws "not found": it returns an empty Optional and the CRUD service decides.
 */
public interface RunbookRepository {

    /** Every runbook, ordered by code; empty list when there are none. */
    List<Runbook> findAll();

    /** By readable code, e.g. {@code RB-01}. */
    Optional<Runbook> findByCode(String code);

    /** True if a runbook already uses this code (codes are unique). */
    boolean existsByCode(String code);

    /** Inserts a new runbook or updates an existing one (same id); returns what was stored. */
    Runbook save(Runbook runbook);
}
