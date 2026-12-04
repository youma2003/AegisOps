package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data access to table anomaly_record. Only {@link JpaAnomalyRecordRepository} uses it. */
public interface AnomalyRecordJpaRepository extends JpaRepository<AnomalyRecordEntity, UUID> {

    /** SELECT ... WHERE anomaly_id = ? (unique) */
    Optional<AnomalyRecordEntity> findByAnomalyId(String anomalyId);

    /** SELECT ... WHERE server_key = ? AND resolved_at IS NULL ORDER BY detected_at DESC */
    List<AnomalyRecordEntity> findByServerKeyAndResolvedAtIsNullOrderByDetectedAtDesc(String serverKey);
}
