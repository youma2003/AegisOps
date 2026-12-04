package io.aegisops.shield.dal.jpa;

import java.util.ArrayList;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
import jakarta.persistence.criteria.Predicate;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.dal.api.AnomalyRecordRepository;
import io.aegisops.shield.infra.AnomalyRecord;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Implements {@link AnomalyRecordRepository} with JPA. Takes and returns {@link AnomalyRecord} records only. */
@Repository
public class JpaAnomalyRecordRepository implements AnomalyRecordRepository {

    private final AnomalyRecordJpaRepository jpa;

    public JpaAnomalyRecordRepository(AnomalyRecordJpaRepository jpa) {
        this.jpa = jpa;
    }

    /** Flushes right away, so the same anomalyId twice fails here, inside save(). */
    @Override
    @Transactional
    public AnomalyRecord save(AnomalyRecord anomaly) {
        AnomalyRecordEntity entity = jpa.findById(anomaly.id())
                .map(existing -> {
                    existing.copyFrom(anomaly);
                    return existing;
                })
                .orElseGet(() -> AnomalyRecordEntity.newFrom(anomaly));
        return jpa.saveAndFlush(entity).toRecord();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnomalyRecord> findById(UUID id) {
        return jpa.findById(id).map(AnomalyRecordEntity::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnomalyRecord> findByAnomalyId(String anomalyId) {
        return jpa.findByAnomalyId(anomalyId).map(AnomalyRecordEntity::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnomalyRecord> findActiveByServerKey(String serverKey) {
        return jpa.findByServerKeyAndResolvedAtIsNullOrderByDetectedAtDesc(serverKey).stream()
                .map(AnomalyRecordEntity::toRecord).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public int countBySuspectIpSince(String ip, Instant since) {
        return Math.toIntExact(jpa.countBySuspectIpSince(ip, since));
    }

    /** Newest first; the id breaks ties so pages never overlap. Filters that are null are left out. */
    @Override
    @Transactional(readOnly = true)
    public PageResult<AnomalyRecord> search(String serverKey, Instant from, PageQuery page) {
        Specification<AnomalyRecordEntity> filter = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (serverKey != null) {
                where.add(cb.equal(root.get("serverKey"), serverKey));
            }
            if (from != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("detectedAt"), from));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        Page<AnomalyRecordEntity> found = jpa.findAll(filter, PageRequest.of(page.page(), page.size(),
                Sort.by(Sort.Direction.DESC, "detectedAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        return PageResult.of(found.map(AnomalyRecordEntity::toRecord).getContent(), page, found.getTotalElements());
    }
}
