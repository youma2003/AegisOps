package io.aegisops.telemetry.service;

import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.StartChaosCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The facade only delegates: each method reaches the right business service. */
@ExtendWith(MockitoExtension.class)
class TelemetryModuleImplTest {

    @Mock ServerService servers;
    @Mock ChaosService chaos;
    @InjectMocks TelemetryModuleImpl module;

    @Test
    void remediationsGoToServerService() {
        RemediationCommand command = new RemediationCommand("web-01", UUID.randomUUID(), "DDoS", "inc-1");
        ActionOutcome ok = new ActionOutcome(true, "ok", UUID.randomUUID());
        when(servers.isolate(command)).thenReturn(ok);

        assertThat(module.isolateServer(command)).isSameAs(ok);
        module.reintegrateServer(command);
        module.restartServer(command);
        module.listServers();
        module.getServer("web-01");
        module.getLiveMetrics("web-01");

        verify(servers).reintegrate(command);
        verify(servers).restart(command);
        verify(servers).listServers();
        verify(servers).getServer("web-01");
        verify(servers).getLiveMetrics("web-01");
    }

    @Test
    void chaosGoesToChaosService() {
        StartChaosCommand start = new StartChaosCommand("DDoS on web-01", "alice");

        module.startChaos(start);
        module.stopChaos("web-01");
        module.listChaosScenarios();

        verify(chaos).startChaos(start);
        verify(chaos).stopChaos("web-01");
        verify(chaos).listScenarios();
    }
}
