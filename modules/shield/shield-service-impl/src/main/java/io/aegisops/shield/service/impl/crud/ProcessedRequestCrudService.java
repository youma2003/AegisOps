package io.aegisops.shield.service.impl.crud;

import io.aegisops.shield.dal.api.ProcessedRequestRepository;
import io.aegisops.shield.infra.ProcessedRequest;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** The only owner of {@link ProcessedRequestRepository}. */
@Service
public class ProcessedRequestCrudService {

    private final ProcessedRequestRepository repository;

    public ProcessedRequestCrudService(ProcessedRequestRepository repository) {
        this.repository = repository;
    }

    public Optional<ProcessedRequest> findByKey(String idempotencyKey) {
        return repository.findByIdempotencyKey(idempotencyKey);
    }

    public ProcessedRequest save(ProcessedRequest request) {
        return repository.save(request);
    }
}
