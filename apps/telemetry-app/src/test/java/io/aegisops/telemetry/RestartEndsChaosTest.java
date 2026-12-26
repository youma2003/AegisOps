package io.aegisops.telemetry;

import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.dal.ProbeGateway;
import io.aegisops.telemetry.dal.TelemetryEventPublisher;
import io.aegisops.telemetry.infra.ProbeResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A restart ends the chaos of the server, on the real app and a real PostgreSQL (Docker must be running): the same
 * scenario can then be started again instead of answering 409. Only the probe and Kafka are replaced.
 */
@SpringBootTest(properties = {
        "aegis.probe.sync-initial-delay-ms=600000",
        "aegis.grpc.port=0",
        "aegis.grpc.internal-token=test-token",
        "aegisops.security.jwt.secret=a-test-secret-that-is-at-least-32-bytes-long"})
@Testcontainers
class RestartEndsChaosTest {

    private static final String SCENARIO = "CPU spike on db-01";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @MockitoBean ProbeGateway probe;
    @MockitoBean TelemetryEventPublisher events;
    @Autowired TelemetryModule telemetry;

    @Test
    void afterARestart_theSameChaosCanBeStartedAgain() {
        when(probe.startChaos(any(), eq("db-01"))).thenReturn("c-1", "c-2");
        when(probe.restartServer("db-01")).thenReturn(new ProbeResult(true, "db-01 restarted", UUID.randomUUID()));
        telemetry.startChaos(new StartChaosCommand(SCENARIO, "alice"));

        telemetry.restartServer(new RemediationCommand("db-01", UUID.randomUUID(), "memory leak", "inc-1-2"));
        verify(events).chaosStopped(any());

        ChaosRunView second = telemetry.startChaos(new StartChaosCommand(SCENARIO, "alice"));
        assertThat(second.chaosId()).isEqualTo("c-2");
    }
}
