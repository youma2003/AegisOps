package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.dal.RunbookRepository;
import io.aegisops.commander.infra.Runbook;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * {@link RunbookRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link RunbookEntity} and the domain {@link Runbook}: nothing JPA leaks out.
 */
@Repository
@Transactional(readOnly = true)
class JpaRunbookRepository implements RunbookRepository {

    private final RunbookJpaRepository jpa;

    JpaRunbookRepository(RunbookJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<Runbook> findAll() {
        return jpa.findAllByOrderByCodeAsc().stream().map(RunbookEntity::toRecord).toList();
    }

    @Override
    public Optional<Runbook> findByCode(String code) {
        return jpa.findByCode(code).map(RunbookEntity::toRecord);
    }

    @Override
    public boolean existsByCode(String code) {
        return jpa.existsByCode(code);
    }

    /**
     * Same id already stored: updates its title and content in place (bumps version). New id: inserts.
     * Flushes right away, so a broken constraint (a code already used) fails here, inside save().
     */
    @Override
    @Transactional
    public Runbook save(Runbook runbook) {
        RunbookEntity entity = jpa.findById(runbook.id())
                .map(existing -> {
                    existing.copyFrom(runbook);
                    return existing;
                })
                .orElseGet(() -> RunbookEntity.from(runbook));
        return jpa.saveAndFlush(entity).toRecord();
    }
}
