package io.aegisops.shield.dal.api;

import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.shield.infra.AnomalyRecord;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the history of detected anomalies (table anomaly_record).
 * Implemented by shield-dal-jpa; used by the anomaly service in shield-service-impl
 * (written when CriticalAnomalyDetectedEvent arrives, closed when aegis.remediation.completed arrives).
 * No delete: this is history.
 */
public interface AnomalyRecordRepository {

    /**
     * Inserts a new anomaly, or updates it (e.g. after {@link AnomalyRecord#resolve}) if one with the same id
     * already exists. Returns what was saved. A second record with the same anomalyId is refused by the database.
     */
    AnomalyRecord save(AnomalyRecord anomaly);

    /** The record with this id, or an empty Optional if there is none. */
    Optional<AnomalyRecord> findById(UUID id);

    /**
     * The record of the engine's anomaly id (unique), or an empty Optional.
     * Lets the Kafka listener ignore an event it already stored (idempotency).
     */
    Optional<AnomalyRecord> findByAnomalyId(String anomalyId);

    /** The anomalies still open (not resolved) on this server, newest first. */
    List<AnomalyRecord> findActiveByServerKey(String serverKey);

    /** How many anomalies detected at or after {@code since} list {@code ip} among their suspect IPs. */
    int countBySuspectIpSince(String ip, Instant since);

    /**
     * Anomaly history, newest first ({@code GET /api/v1/anomalies?serverId=&from=}).
     *
     * @param serverKey only this server; {@code null} = every server
     * @param from      only anomalies detected at or after this time; {@code null} = from the beginning
     */
    PageResult<AnomalyRecord> search(String serverKey, Instant from, PageQuery page);
}
