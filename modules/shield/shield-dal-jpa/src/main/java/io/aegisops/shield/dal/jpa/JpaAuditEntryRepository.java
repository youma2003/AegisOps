package io.aegisops.shield.dal.jpa;

import java.util.ArrayList;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import jakarta.persistence.criteria.Predicate;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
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

    /** Newest first; the id breaks ties so pages never overlap. Filters that are null are left out. */
    @Override
    @Transactional(readOnly = true)
    public PageResult<AuditEntry> search(String actor, String action, PageQuery page) {
        Specification<AuditEntryEntity> filter = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (actor != null) {
                where.add(cb.equal(root.get("actor"), actor));
            }
            if (action != null) {
                where.add(cb.equal(root.get("action"), action));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        Page<AuditEntryEntity> found = jpa.findAll(filter, PageRequest.of(page.page(), page.size(),
                Sort.by(Sort.Direction.DESC, "at").and(Sort.by(Sort.Direction.DESC, "id"))));
        return PageResult.of(found.map(AuditEntryEntity::toRecord).getContent(), page, found.getTotalElements());
    }
}
