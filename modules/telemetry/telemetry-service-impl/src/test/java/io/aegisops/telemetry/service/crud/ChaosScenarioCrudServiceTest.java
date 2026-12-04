package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.ChaosScenarioRepository;
import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.ChaosType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
class ChaosScenarioCrudServiceTest {

    private static final UUID WEB = UUID.randomUUID();

    @Mock
    ChaosScenarioRepository repository;

    ChaosScenarioCrudService service;

    @BeforeEach
    void setUp() {
        service = new ChaosScenarioCrudService(repository);
    }

    @Test
    void findAll_returnsWhatTheRepositoryHas() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findAll()).thenReturn(List.of(ddos));

        assertThat(service.findAll()).containsExactly(ddos);
    }

    @Test
    void getByName_returnsTheScenario() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findByName("DDoS on web-01")).thenReturn(Optional.of(ddos));

        assertThat(service.getByName("DDoS on web-01")).isEqualTo(ddos);
    }

    @Test
    void getByName_unknown_throwsNotFound() {
        when(repository.findByName("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByName("nope"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("ChaosScenario nope not found");
    }

    @Test
    void getById_unknown_throwsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(id)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void findByTargetServerId_returnsThatServersScenarios() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findByTargetServerId(WEB)).thenReturn(List.of(ddos));

        assertThat(service.findByTargetServerId(WEB)).containsExactly(ddos);
    }

    @Test
    void add_newScenario_isSaved() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findById(ddos.id())).thenReturn(Optional.empty());
        when(repository.existsByName("DDoS on web-01")).thenReturn(false);
        when(repository.save(ddos)).thenReturn(ddos);

        assertThat(service.add(ddos)).isEqualTo(ddos);
    }

    @Test
    void add_existingId_throwsConflict_andSavesNothing() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findById(ddos.id())).thenReturn(Optional.of(ddos));

        assertThatThrownBy(() -> service.add(ddos)).isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void add_nameAlreadyUsed_throwsConflict_andSavesNothing() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findById(ddos.id())).thenReturn(Optional.empty());
        when(repository.existsByName("DDoS on web-01")).thenReturn(true);

        assertThatThrownBy(() -> service.add(ddos))
                .isInstanceOf(ConflictException.class)
                .hasMessage("ChaosScenario DDoS on web-01 already exists");
        verify(repository, never()).save(any());
    }

    @Test
    void update_sameName_isSaved_withoutCheckingTheName() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        ChaosScenario stronger = new ChaosScenario(ddos.id(), ddos.name(), ddos.type(), 0.9, 120,
                ddos.targetServerId(), ddos.attackerIps());
        when(repository.findById(ddos.id())).thenReturn(Optional.of(ddos));
        when(repository.save(stronger)).thenReturn(stronger);

        assertThat(service.update(stronger)).isEqualTo(stronger);
        verify(repository, never()).existsByName(any());
    }

    @Test
    void update_unknownId_throwsNotFound_andSavesNothing() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findById(ddos.id())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(ddos)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void update_renamedToAnUsedName_throwsConflict_andSavesNothing() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        ChaosScenario renamed = new ChaosScenario(ddos.id(), "Big DDoS", ddos.type(), ddos.intensity(),
                ddos.durationS(), ddos.targetServerId(), ddos.attackerIps());
        when(repository.findById(ddos.id())).thenReturn(Optional.of(ddos));
        when(repository.existsByName("Big DDoS")).thenReturn(true);

        assertThatThrownBy(() -> service.update(renamed)).isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void remove_existing_deletesIt() {
        ChaosScenario ddos = ddos("DDoS on web-01");
        when(repository.findById(ddos.id())).thenReturn(Optional.of(ddos));

        service.remove(ddos.id());

        verify(repository).deleteById(ddos.id());
    }

    @Test
    void remove_unknown_throwsNotFound_andDeletesNothing() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.remove(id)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).deleteById(any());
    }

    /** A DDOS_FLOOD scenario on web-01 from two attacker IPs. */
    private static ChaosScenario ddos(String name) {
        return new ChaosScenario(UUID.randomUUID(), name, ChaosType.DDOS_FLOOD, 0.8, 60, WEB,
                List.of("203.0.113.7", "198.51.100.23"));
    }
}
