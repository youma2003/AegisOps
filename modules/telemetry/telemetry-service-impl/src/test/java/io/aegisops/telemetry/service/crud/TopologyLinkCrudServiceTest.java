package io.aegisops.telemetry.service.crud;

import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.dal.TopologyLinkRepository;
import io.aegisops.telemetry.infra.LinkType;
import io.aegisops.telemetry.infra.TopologyLink;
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
class TopologyLinkCrudServiceTest {

    private static final UUID WEB = UUID.randomUUID();
    private static final UUID DB = UUID.randomUUID();

    @Mock
    TopologyLinkRepository repository;

    TopologyLinkCrudService service;

    @BeforeEach
    void setUp() {
        service = new TopologyLinkCrudService(repository);
    }

    @Test
    void findAll_returnsWhatTheRepositoryHas() {
        TopologyLink link = link();
        when(repository.findAll()).thenReturn(List.of(link));

        assertThat(service.findAll()).containsExactly(link);
    }

    @Test
    void findByServerId_returnsTheServersLinks() {
        TopologyLink link = link();
        when(repository.findByServerId(DB)).thenReturn(List.of(link));

        assertThat(service.findByServerId(DB)).containsExactly(link);
    }

    @Test
    void getById_unknown_throwsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(id))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("TopologyLink " + id + " not found");
    }

    @Test
    void add_newLink_isSaved() {
        TopologyLink link = link();
        when(repository.findById(link.id())).thenReturn(Optional.empty());
        when(repository.exists(WEB, DB, LinkType.DB)).thenReturn(false);
        when(repository.save(link)).thenReturn(link);

        assertThat(service.add(link)).isEqualTo(link);
    }

    @Test
    void add_existingId_throwsConflict_andSavesNothing() {
        TopologyLink link = link();
        when(repository.findById(link.id())).thenReturn(Optional.of(link));

        assertThatThrownBy(() -> service.add(link)).isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void add_sameFromToType_throwsConflict_andSavesNothing() {
        TopologyLink duplicate = link();   // new id, but web -> db (DB) is already there
        when(repository.findById(duplicate.id())).thenReturn(Optional.empty());
        when(repository.exists(WEB, DB, LinkType.DB)).thenReturn(true);

        assertThatThrownBy(() -> service.add(duplicate))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("(DB) already exists");
        verify(repository, never()).save(any());
    }

    @Test
    void remove_existing_deletesIt() {
        TopologyLink link = link();
        when(repository.findById(link.id())).thenReturn(Optional.of(link));

        service.remove(link.id());

        verify(repository).deleteById(link.id());
    }

    @Test
    void remove_unknown_throwsNotFound_andDeletesNothing() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.remove(id)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).deleteById(any());
    }

    /** web -> db, type DB, with a fresh id. */
    private static TopologyLink link() {
        return new TopologyLink(UUID.randomUUID(), WEB, DB, LinkType.DB);
    }
}
