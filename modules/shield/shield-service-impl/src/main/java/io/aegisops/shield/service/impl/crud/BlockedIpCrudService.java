package io.aegisops.shield.service.impl.crud;

import io.aegisops.shield.dal.api.BlockedIpRepository;
import io.aegisops.shield.infra.BlockedIp;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The only owner of {@link BlockedIpRepository}. */
@Service
public class BlockedIpCrudService {

    private final BlockedIpRepository repository;

    public BlockedIpCrudService(BlockedIpRepository repository) {
        this.repository = repository;
    }

    public BlockedIp save(BlockedIp block) {
        return repository.save(block);
    }

    public Optional<BlockedIp> findById(UUID id) {
        return repository.findById(id);
    }

    public List<BlockedIp> findActive(Instant now) {
        return repository.findActive(now);
    }

    public List<BlockedIp> findActiveByIp(String ip, Instant now) {
        return repository.findActiveByIp(ip, now);
    }

    public void delete(UUID id) {
        repository.deleteById(id);
    }

    public List<BlockedIp> findExpired(Instant now) {
        return repository.findExpired(now);
    }

    public int deleteExpired(Instant now) {
        return repository.deleteExpired(now);
    }
}
