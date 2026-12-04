package io.aegisops.telemetry.service.crud;

import io.aegisops.telemetry.dal.ProcessedRequestRepository;
import io.aegisops.telemetry.infra.ProcessedRequest;
import io.aegisops.telemetry.infra.RemediationOperation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Unit tests: the repository is a Mockito mock, so only the CRUD service's own behaviour is tested. */
@ExtendWith(MockitoExtension.class)
class ProcessedRequestCrudServiceTest {

    @Mock
    ProcessedRequestRepository repository;

    ProcessedRequestCrudService service;

    @BeforeEach
    void setUp() {
        service = new ProcessedRequestCrudService(repository);
    }

    @Test
    void findByKey_notProcessedYet_isAnEmptyOptional_notAnError() {
        when(repository.findByKey("inc-77-1")).thenReturn(Optional.empty());

        assertThat(service.findByKey("inc-77-1")).isEmpty();
    }

    @Test
    void findByKey_processedBefore_returnsTheStoredOutcome() {
        ProcessedRequest done = isolated();
        when(repository.findByKey("inc-77-1")).thenReturn(Optional.of(done));

        assertThat(service.findByKey("inc-77-1")).contains(done);
    }

    @Test
    void append_storesTheOutcome_andReturnsIt() {
        ProcessedRequest done = isolated();
        when(repository.append(done)).thenReturn(done);

        assertThat(service.append(done)).isEqualTo(done);
    }

    private static ProcessedRequest isolated() {
        return new ProcessedRequest("inc-77-1", RemediationOperation.ISOLATE, "web-01", true, "web-01 isolated",
                UUID.randomUUID(), Instant.parse("2026-12-04T10:01:00Z"));
    }
}
