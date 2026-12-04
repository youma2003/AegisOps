package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.ServerRepository;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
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
class ServerCrudServiceTest {

    @Mock
    ServerRepository repository;

    ServerCrudService service;

    @BeforeEach
    void setUp() {
        service = new ServerCrudService(repository);
    }

    @Test
    void findAll_returnsWhatTheRepositoryHas() {
        Server web = server("web-01");
        when(repository.findAll()).thenReturn(List.of(web));

        assertThat(service.findAll()).containsExactly(web);
    }

    @Test
    void getByKey_returnsTheServer() {
        Server web = server("web-01");
        when(repository.findByKey("web-01")).thenReturn(Optional.of(web));

        assertThat(service.getByKey("web-01")).isEqualTo(web);
    }

    @Test
    void getByKey_unknown_throwsNotFound() {
        when(repository.findByKey("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByKey("nope"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Server nope not found");
    }

    @Test
    void getById_unknown_throwsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(id)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void add_newServer_isSaved() {
        Server web = server("web-01");
        when(repository.findById(web.id())).thenReturn(Optional.empty());
        when(repository.existsByKey("web-01")).thenReturn(false);
        when(repository.save(web)).thenReturn(web);

        assertThat(service.add(web)).isEqualTo(web);
        verify(repository).save(web);
    }

    @Test
    void add_existingId_throwsConflict_andSavesNothing() {
        Server web = server("web-01");
        when(repository.findById(web.id())).thenReturn(Optional.of(web));

        assertThatThrownBy(() -> service.add(web)).isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void add_keyAlreadyUsed_throwsConflict_andSavesNothing() {
        Server web = server("web-01");
        when(repository.findById(web.id())).thenReturn(Optional.empty());
        when(repository.existsByKey("web-01")).thenReturn(true);

        assertThatThrownBy(() -> service.add(web))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Server web-01 already exists");
        verify(repository, never()).save(any());
    }

    @Test
    void update_existing_sameKey_isSaved_withoutCheckingTheKey() {
        Server web = server("web-01");
        Server degraded = web.withStatus(ServerStatus.DEGRADED);
        when(repository.findById(web.id())).thenReturn(Optional.of(web));
        when(repository.save(degraded)).thenReturn(degraded);

        assertThat(service.update(degraded)).isEqualTo(degraded);
        verify(repository, never()).existsByKey(any());
    }

    @Test
    void update_unknownId_throwsNotFound_andSavesNothing() {
        Server web = server("web-01");
        when(repository.findById(web.id())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(web)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void update_newKeyUsedByAnotherServer_throwsConflict_andSavesNothing() {
        Server web = server("web-01");
        Server renamed = new Server(web.id(), "web-02", web.name(), web.zone(), web.status(),
                web.baselineCpu(), web.baselineMem());
        when(repository.findById(web.id())).thenReturn(Optional.of(web));
        when(repository.existsByKey("web-02")).thenReturn(true);

        assertThatThrownBy(() -> service.update(renamed)).isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void remove_existing_deletesIt() {
        Server web = server("web-01");
        when(repository.findById(web.id())).thenReturn(Optional.of(web));

        service.remove(web.id());

        verify(repository).deleteById(web.id());
    }

    @Test
    void remove_unknown_throwsNotFound_andDeletesNothing() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.remove(id)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).deleteById(any());
    }

    private static Server server(String key) {
        return new Server(UUID.randomUUID(), key, "Server " + key, "eu-west-1a", ServerStatus.UP, 20.0, 35.0);
    }
}
