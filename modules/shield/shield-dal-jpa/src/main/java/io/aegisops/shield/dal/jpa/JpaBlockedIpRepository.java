package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.dal.api.BlockedIpRepository;
import io.aegisops.shield.infra.BlockedIp;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Implements {@link BlockedIpRepository} with JPA. Takes and returns {@link BlockedIp} records only. */
@Repository
public class JpaBlockedIpRepository implements BlockedIpRepository {

    private final BlockedIpJpaRepository jpa;

    public JpaBlockedIpRepository(BlockedIpJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    @Transactional
    public BlockedIp save(BlockedIp block) {
        BlockedIpEntity entity = jpa.findById(block.id())
                .map(existing -> {
                    existing.copyFrom(block);
                    return existing;
                })
                .orElseGet(() -> BlockedIpEntity.newFrom(block));
        return jpa.saveAndFlush(entity).toRecord();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BlockedIp> findById(UUID id) {
        return jpa.findById(id).map(BlockedIpEntity::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlockedIp> findActive(Instant now) {
        return jpa.findActive(now).stream().map(BlockedIpEntity::toRecord).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlockedIp> findActiveByIp(String ip, Instant now) {
        return jpa.findActiveByIp(ip, now).stream().map(BlockedIpEntity::toRecord).toList();
    }

    @Override
    @Transactional
    public void deleteById(UUID id) {
        jpa.deleteById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlockedIp> findExpired(Instant now) {
        return jpa.findExpired(now).stream().map(BlockedIpEntity::toRecord).toList();
    }

    @Override
    @Transactional
    public int deleteExpired(Instant now) {
        return jpa.deleteExpired(now);
    }
}
