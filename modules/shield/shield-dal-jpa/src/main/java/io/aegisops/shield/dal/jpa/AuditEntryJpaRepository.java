package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Spring Data access to table audit_entry. Only {@link JpaAuditEntryRepository} uses it. */
public interface AuditEntryJpaRepository extends JpaRepository<AuditEntryEntity, UUID>,
        JpaSpecificationExecutor<AuditEntryEntity> {

    /** SELECT ... ORDER BY at DESC LIMIT ? (the limit comes from the Pageable) */
    List<AuditEntryEntity> findAllByOrderByAtDesc(Pageable page);
}
