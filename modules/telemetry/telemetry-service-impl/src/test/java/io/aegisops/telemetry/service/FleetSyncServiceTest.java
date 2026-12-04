package io.aegisops.telemetry.service;

import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.dal.ProbeUnavailableException;
import io.aegisops.telemetry.infra.ProbeResult;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.service.crud.ServerCrudService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetSyncServiceTest {

    @Mock ServerCrudService servers;
    @Mock ProbeGateway probe;
    @InjectMocks FleetSyncService sync;

    private final Server web = server("web-01");
    private final Server db = server("db-01");

    @Test
    void registersEveryServer() {
        when(servers.findAll()).thenReturn(List.of(web, db));
        when(probe.registerServer(any())).thenReturn(new ProbeResult(true, "registered", UUID.randomUUID()));

        assertThat(sync.registerFleetOnProbe()).isEqualTo(2);
        verify(probe).registerServer(web);
        verify(probe).registerServer(db);
    }

    @Test
    void probeDown_stopsTheRound_withoutThrowing() {
        when(servers.findAll()).thenReturn(List.of(web, db));
        when(probe.registerServer(any())).thenThrow(new ProbeUnavailableException("UNAVAILABLE", null));

        assertThat(sync.registerFleetOnProbe()).isZero();
        verify(probe, times(1)).registerServer(any());
    }

    private static Server server(String key) {
        return new Server(UUID.randomUUID(), key, key, "eu-west-1a", ServerStatus.UP, 20, 35);
    }
}
