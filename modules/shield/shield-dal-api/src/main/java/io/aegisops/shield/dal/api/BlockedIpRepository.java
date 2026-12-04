package io.aegisops.shield.dal.api;

import io.aegisops.shield.infra.BlockedIp;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the blocklist (table blocked_ip).
 * Implemented by shield-dal-jpa; used by the blocklist service in shield-service-impl.
 * "Active" means not expired at the given instant: {@code expires_at} is null (permanent) or after {@code now}.
 * The caller passes {@code now}, so tests can control the clock.
 */
public interface BlockedIpRepository {

    /** Inserts a new block, or updates it if a block with the same id already exists. Returns what was saved. */
    BlockedIp save(BlockedIp block);

    /** The block with this id, or an empty Optional if there is none. */
    Optional<BlockedIp> findById(UUID id);

    /** Every block still active at {@code now}, newest first. */
    List<BlockedIp> findActive(Instant now);

    /** The blocks of this IP still active at {@code now} (one per protected server), newest first. */
    List<BlockedIp> findActiveByIp(String ip, Instant now);

    /** Deletes the block (unblock). Does nothing if it does not exist. */
    void deleteById(UUID id);

    /** Every block that expired at or before {@code now} (permanent blocks never expire), oldest first. */
    List<BlockedIp> findExpired(Instant now);

    /** Deletes every block that expired at or before {@code now}; returns how many were deleted. */
    int deleteExpired(Instant now);
}
