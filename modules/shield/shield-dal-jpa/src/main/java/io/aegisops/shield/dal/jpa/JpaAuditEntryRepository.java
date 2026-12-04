package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.Checks;
import io.aegisops.shield.dal.api.AuditEntryRepository;
import io.aegisops.shield.infra.AuditEntry;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Implements {@link AuditEntryRepository} with JPA. Only inserts and reads: there is deliberately no
 * update or delete here, and the database refuses them anyway.
 */
@Repository
public class JpaAuditEntryRepository implements AuditEntryRepository {

    private final AuditEntryJpaRepository jpa;

    public JpaAuditEntryRepository(AuditEntryJpaRepository jpa) {
        this.jpa = jpa;
    }

    /** Flushes right away, so a duplicate id fails here, inside append(). */
    @Override
    @Transactional
    public AuditEntry append(AuditEntry entry) {
        jpa.saveAndFlush(AuditEntryEntity.from(entry));
        return entry;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEntry> findLatest(int limit) {
        Checks.positive(limit, "limit");
        return jpa.findAllByOrderByAtDesc(PageRequest.of(0, limit)).stream()
                .map(AuditEntryEntity::toRecord).toList();
    }
}
