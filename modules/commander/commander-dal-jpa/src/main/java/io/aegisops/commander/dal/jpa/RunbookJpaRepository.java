package io.aegisops.commander.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to the {@code runbook} table: Spring writes the SQL from the method names.
 * Internal to this module: only {@link JpaRunbookRepository} uses it.
 */
interface RunbookJpaRepository extends JpaRepository<RunbookEntity, UUID> {

    /** SELECT ... ORDER BY code ASC */
    List<RunbookEntity> findAllByOrderByCodeAsc();

    /** SELECT ... WHERE code = ? (unique) */
    Optional<RunbookEntity> findByCode(String code);

    /** SELECT count(*) > 0 ... WHERE code = ? */
    boolean existsByCode(String code);
}
