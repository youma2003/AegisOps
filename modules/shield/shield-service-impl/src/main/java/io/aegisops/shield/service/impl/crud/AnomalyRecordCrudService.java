package io.aegisops.shield.service.impl.crud;

import io.aegisops.shield.dal.api.AnomalyRecordRepository;
import io.aegisops.shield.infra.AnomalyRecord;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The only owner of {@link AnomalyRecordRepository}. */
@Service
public class AnomalyRecordCrudService {

    private final AnomalyRecordRepository repository;

    public AnomalyRecordCrudService(AnomalyRecordRepository repository) {
        this.repository = repository;
    }

    public AnomalyRecord save(AnomalyRecord anomaly) {
        return repository.save(anomaly);
    }

    public Optional<AnomalyRecord> findByAnomalyId(String anomalyId) {
        return repository.findByAnomalyId(anomalyId);
    }

    public List<AnomalyRecord> findActiveByServerKey(String serverKey) {
        return repository.findActiveByServerKey(serverKey);
    }

    public int countBySuspectIpSince(String ip, Instant since) {
        return repository.countBySuspectIpSince(ip, since);
    }
}
