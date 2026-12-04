package io.aegisops.shield.dal.jpa;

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
}
