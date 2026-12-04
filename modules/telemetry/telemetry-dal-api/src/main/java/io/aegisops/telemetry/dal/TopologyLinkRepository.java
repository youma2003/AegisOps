package io.aegisops.telemetry.dal;

import io.aegisops.telemetry.infra.LinkType;
import io.aegisops.telemetry.infra.TopologyLink;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link TopologyLink}s (table {@code topology_link}). Owned by TopologyLinkCrudService.
 *
 * <p>Works with domain records, never with storage entities: mapping is the implementation's job.
 * Never throws "not found": it returns an empty Optional and the CRUD service decides.
 * A link is never edited: it is created or removed.
 */
public interface TopologyLinkRepository {

    /** Every link; empty list when there are none. */
    List<TopologyLink> findAll();

    /** By database id. */
    Optional<TopologyLink> findById(UUID id);

    /** Every link where this server is either end (from or to); empty list when none. Used for neighbours. */
    List<TopologyLink> findByServerId(UUID serverId);

    /** True if this exact link already exists (same from, same to, same type). */
    boolean exists(UUID fromServerId, UUID toServerId, LinkType linkType);

    /** Stores the link; returns what was stored. */
    TopologyLink save(TopologyLink link);

    /** Removes the link; does nothing if the id is unknown. */
    void deleteById(UUID id);
}