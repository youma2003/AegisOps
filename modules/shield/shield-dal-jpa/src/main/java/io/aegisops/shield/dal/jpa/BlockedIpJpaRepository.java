package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Spring Data access to table blocked_ip. Only {@link JpaBlockedIpRepository} uses it. */
public interface BlockedIpJpaRepository extends JpaRepository<BlockedIpEntity, UUID> {

    @Query("""
            SELECT b FROM BlockedIpEntity b
            WHERE b.expiresAt IS NULL OR b.expiresAt > :now
            ORDER BY b.blockedAt DESC""")
    List<BlockedIpEntity> findActive(@Param("now") Instant now);

    @Query("""
            SELECT b FROM BlockedIpEntity b
            WHERE b.ip = :ip AND (b.expiresAt IS NULL OR b.expiresAt > :now)
            ORDER BY b.blockedAt DESC""")
    List<BlockedIpEntity> findActiveByIp(@Param("ip") String ip, @Param("now") Instant now);

    @Query("""
            SELECT b FROM BlockedIpEntity b
            WHERE b.expiresAt IS NOT NULL AND b.expiresAt <= :now
            ORDER BY b.expiresAt""")
    List<BlockedIpEntity> findExpired(@Param("now") Instant now);

    /** One DELETE statement; clears the JPA cache so no stale expired block is read afterwards. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM BlockedIpEntity b WHERE b.expiresAt IS NOT NULL AND b.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
