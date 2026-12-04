package io.aegisops.telemetry.service.crud;

import io.aegisops.telemetry.dal.ProcessedRequestRepository;
import io.aegisops.telemetry.infra.ProcessedRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * The only owner of {@link ProcessedRequestRepository}: the remediation requests already executed.
 *
 * <p>No business logic here: ServerService checks the key before acting and appends the outcome after acting,
 * in the same transaction as the status change. "Not processed yet" is a normal answer, so {@link #findByKey}
 * returns an Optional. Append-only. Owns the transaction boundary.
 */
@Service
@Transactional
public class ProcessedRequestCrudService {

    private final ProcessedRequestRepository repository;

    public ProcessedRequestCrudService(ProcessedRequestRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<ProcessedRequest> findByKey(String idempotencyKey) {
        return repository.findByKey(idempotencyKey);
    }

    public ProcessedRequest append(ProcessedRequest request) {
        return repository.append(request);
    }
}
