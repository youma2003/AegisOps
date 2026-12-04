package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.ChaosRunRepository;
import io.aegisops.telemetry.infra.ChaosRun;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests: the repository is a Mockito mock, so only the CRUD service's own decisions are tested. */
@ExtendWith(MockitoExtension.class)
class ChaosRunCrudServiceTest {

    private static final UUID SCENARIO = UUID.randomUUID();
    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    @Mock
    ChaosRunRepository repository;

    ChaosRunCrudService service;

    @BeforeEach
    void setUp() {
        service = new ChaosRunCrudService(repository);
    }

    @Test
    void findByScenarioId_returnsTheHistory() {
        ChaosRun run = running("c-1");
        when(repository.findByScenarioId(SCENARIO)).thenReturn(List.of(run));

        assertThat(service.findByScenarioId(SCENARIO)).containsExactly(run);
    }

    @Test
    void findActive_noRun_isAnEmptyOptional_notAnError() {
        when(repository.findActiveByScenarioId(SCENARIO)).thenReturn(Optional.empty());
        when(repository.findActiveByChaosId("c-1")).thenReturn(Optional.empty());

        assertThat(service.findActiveByScenarioId(SCENARIO)).isEmpty();
        assertThat(service.findActiveByChaosId("c-1")).isEmpty();
    }

    @Test
    void getById_unknown_throwsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(id))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("ChaosRun " + id + " not found");
    }

    @Test
    void add_firstRunningRun_isSaved() {
        ChaosRun run = running("c-1");
        when(repository.findById(run.id())).thenReturn(Optional.empty());
        when(repository.findActiveByScenarioId(SCENARIO)).thenReturn(Optional.empty());
        when(repository.findActiveByChaosId("c-1")).thenReturn(Optional.empty());
        when(repository.save(run)).thenReturn(run);

        assertThat(service.add(run)).isEqualTo(run);
    }

    @Test
    void add_scenarioAlreadyRunning_throwsChaosAlreadyRunning_andSavesNothing() {
        ChaosRun second = running("c-2");
        when(repository.findById(second.id())).thenReturn(Optional.empty());
        when(repository.findActiveByScenarioId(SCENARIO)).thenReturn(Optional.of(running("c-1")));

        assertThatThrownBy(() -> service.add(second))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.type()).isEqualTo(ChaosRun.ALREADY_RUNNING));
        verify(repository, never()).save(any());
    }

    @Test
    void add_chaosIdAlreadyRunning_throwsChaosAlreadyRunning_andSavesNothing() {
        ChaosRun run = running("c-1");
        when(repository.findById(run.id())).thenReturn(Optional.empty());
        when(repository.findActiveByScenarioId(SCENARIO)).thenReturn(Optional.empty());
        when(repository.findActiveByChaosId("c-1")).thenReturn(Optional.of(
                ChaosRun.started(UUID.randomUUID(), "c-1", "bob", T0)));   // another scenario, same probe handle

        assertThatThrownBy(() -> service.add(run))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.type()).isEqualTo(ChaosRun.ALREADY_RUNNING));
        verify(repository, never()).save(any());
    }

    @Test
    void add_finishedRun_skipsTheActiveChecks() {
        ChaosRun finished = running("c-1").end(ChaosRunStatus.FAILED, T1);   // e.g. the probe refused it
        when(repository.findById(finished.id())).thenReturn(Optional.empty());
        when(repository.save(finished)).thenReturn(finished);

        assertThat(service.add(finished)).isEqualTo(finished);
        verify(repository, never()).findActiveByScenarioId(any());
    }

    @Test
    void add_existingId_throwsConflict_andSavesNothing() {
        ChaosRun run = running("c-1");
        when(repository.findById(run.id())).thenReturn(Optional.of(run));

        assertThatThrownBy(() -> service.add(run)).isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void update_endedRun_isSaved() {
        ChaosRun run = running("c-1");
        ChaosRun stopped = run.end(ChaosRunStatus.STOPPED, T1);
        when(repository.findById(run.id())).thenReturn(Optional.of(run));
        when(repository.save(stopped)).thenReturn(stopped);

        assertThat(service.update(stopped)).isEqualTo(stopped);
    }

    @Test
    void update_unknownId_throwsNotFound_andSavesNothing() {
        ChaosRun run = running("c-1");
        when(repository.findById(run.id())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(run)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void remove_existing_deletesIt_andUnknownThrowsNotFound() {
        ChaosRun run = running("c-1");
        UUID unknown = UUID.randomUUID();
        when(repository.findById(run.id())).thenReturn(Optional.of(run));
        when(repository.findById(unknown)).thenReturn(Optional.empty());

        service.remove(run.id());
        assertThatThrownBy(() -> service.remove(unknown)).isInstanceOf(NotFoundException.class);

        verify(repository).deleteById(run.id());
        verify(repository, never()).deleteById(unknown);
    }

    /** A RUNNING run of SCENARIO with this probe handle. */
    private static ChaosRun running(String chaosId) {
        return ChaosRun.started(SCENARIO, chaosId, "alice", T0);
    }
}
