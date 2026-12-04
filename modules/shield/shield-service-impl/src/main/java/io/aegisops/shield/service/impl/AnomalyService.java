package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.Checks;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.shield.infra.event.CriticalAnomalyPayload;
import io.aegisops.shield.service.impl.crud.AnomalyRecordCrudService;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * History of the anomalies: opened when CriticalAnomalyDetectedEvent arrives, closed when
 * AutoRemediationCompletedEvent arrives. Both are idempotent, because Kafka can deliver an event twice.
 */
@Service
public class AnomalyService {

    private final AnomalyRecordCrudService anomalies;
    private final AuditEntryCrudService audit;

    public AnomalyService(AnomalyRecordCrudService anomalies, AuditEntryCrudService audit) {
        this.anomalies = anomalies;
        this.audit = audit;
    }

    /** Stores the anomaly; an anomalyId already stored is returned as it is, without a second audit line. */
    @Transactional
    public AnomalyRecord record(CriticalAnomalyPayload event) {
        Checks.notNull(event, "event");
        Optional<AnomalyRecord> known = anomalies.findByAnomalyId(event.anomalyId());
        if (known.isPresent()) {
            return known.get();
        }
        AnomalyRecord saved = anomalies.save(AnomalyRecord.of(event));
        audit.record(AuditActions.SYSTEM, AuditActions.ANOMALY_DETECTED, saved.anomalyId(),
                AuditDetails.with("serverId", saved.serverKey())
                        .and("type", saved.type().name())
                        .and("severity", saved.severity().name())
                        .and("observedValue", saved.observedValue())
                        .and("threshold", saved.threshold())
                        .and("suspectIps", String.join(",", saved.suspectIps()))
                        .json());
        return saved;
    }

    /**
     * Closes the anomaly at {@code at}. Unknown or already closed: nothing happens (empty Optional), so a
     * remediation for an anomaly shield never saw does not fail the Kafka listener.
     */
    @Transactional
    public Optional<AnomalyRecord> resolve(String anomalyId, Instant at) {
        Checks.notBlank(anomalyId, "anomalyId");
        Checks.notNull(at, "at");
        return anomalies.findByAnomalyId(anomalyId)
                .filter(AnomalyRecord::isActive)
                .map(open -> {
                    // An event clock slightly behind the detection must not make the record invalid.
                    Instant closedAt = at.isBefore(open.detectedAt()) ? open.detectedAt() : at;
                    AnomalyRecord closed = anomalies.save(open.resolve(closedAt));
                    audit.record(AuditActions.SYSTEM, AuditActions.ANOMALY_RESOLVED, anomalyId,
                            AuditDetails.with("serverId", closed.serverKey()).json());
                    return closed;
                });
    }

    @Transactional(readOnly = true)
    public List<AnomalyRecord> listActive(String serverKey) {
        Checks.notBlank(serverKey, "serverId");
        return anomalies.findActiveByServerKey(serverKey);
    }

    /** History, newest first; a blank serverKey means every server. */
    @Transactional(readOnly = true)
    public PageResult<AnomalyRecord> history(String serverKey, Instant from, PageQuery page) {
        String server = serverKey == null || serverKey.isBlank() ? null : serverKey.strip();
        return anomalies.search(server, from, page);
    }

    @Transactional(readOnly = true)
    public int countBySuspectIpSince(String ip, Instant since) {
        return anomalies.countBySuspectIpSince(ip, since);
    }
}
