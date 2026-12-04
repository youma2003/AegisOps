package io.aegisops.telemetry.service.crud;

import io.aegisops.telemetry.dal.ServerStatusHistoryRepository;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.ServerStatusChange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests: the repository is a Mockito mock, so only the CRUD service's own behaviour is tested. */
@ExtendWith(MockitoExtension.class)
class ServerStatusHistoryCrudServiceTest {

    private static final UUID WEB = UUID.randomUUID();
    private static final UUID INCIDENT = UUID.randomUUID();
    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00Z");

    @Mock
    ServerStatusHistoryRepository repository;

    ServerStatusHistoryCrudService service;

    @BeforeEach
    void setUp() {
        service = new ServerStatusHistoryCrudService(repository);
    }

    @Test
    void append_storesTheLine_andReturnsIt() {
        ServerStatusChange isolated = isolatedBy(INCIDENT);
        when(repository.append(isolated)).thenReturn(isolated);

        assertThat(service.append(isolated)).isEqualTo(isolated);
    }

    @Test
    void findByServerId_keepsTheRepositoryOrder() {
        ServerStatusChange isolated = isolatedBy(INCIDENT);
        ServerStatusChange back = new ServerStatusChange(UUID.randomUUID(), WEB, ServerStatus.ISOLATED,
                ServerStatus.UP, "reintegrated", null, T0.plusSeconds(300));
        when(repository.findByServerId(WEB)).thenReturn(List.of(isolated, back));

        assertThat(service.findByServerId(WEB)).containsExactly(isolated, back);
    }

    @Test
    void findByIncidentId_returnsThePostMortemTimeline() {
        ServerStatusChange isolated = isolatedBy(INCIDENT);
        when(repository.findByIncidentId(INCIDENT)).thenReturn(List.of(isolated));

        assertThat(service.findByIncidentId(INCIDENT)).containsExactly(isolated);
    }

    @Test
    void removeAllOf_deletesTheServersHistory_evenWhenEmpty() {
        service.removeAllOf(WEB);   // no "not found": a server that never changed has no history

        verify(repository).deleteByServerId(WEB);
    }

    /** web-01 went UP -> ISOLATED because of this commander incident. */
    private static ServerStatusChange isolatedBy(UUID incidentId) {
        return new ServerStatusChange(UUID.randomUUID(), WEB, ServerStatus.UP, ServerStatus.ISOLATED,
                "isolated by commander", incidentId, T0);
    }
}
