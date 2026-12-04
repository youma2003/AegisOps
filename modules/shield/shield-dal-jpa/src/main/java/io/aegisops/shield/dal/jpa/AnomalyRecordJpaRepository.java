package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data access to table anomaly_record. Only {@link JpaAnomalyRecordRepository} uses it. */
public interface AnomalyRecordJpaRepository extends JpaRepository<AnomalyRecordEntity, UUID>,
        JpaSpecificationExecutor<AnomalyRecordEntity> {

    /** SELECT ... WHERE anomaly_id = ? (unique) */
    Optional<AnomalyRecordEntity> findByAnomalyId(String anomalyId);

    /** SELECT ... WHERE server_key = ? AND resolved_at IS NULL ORDER BY detected_at DESC */
    List<AnomalyRecordEntity> findByServerKeyAndResolvedAtIsNullOrderByDetectedAtDesc(String serverKey);

    /** Anomalies since {@code since} that list {@code ip} among their suspects (each anomaly counted once). */
    @Query("""
            SELECT COUNT(DISTINCT a) FROM AnomalyRecordEntity a JOIN a.suspectIps ip
            WHERE ip = :ip AND a.detectedAt >= :since""")
    long countBySuspectIpSince(@Param("ip") String ip, @Param("since") Instant since);
}
