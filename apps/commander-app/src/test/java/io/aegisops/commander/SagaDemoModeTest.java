package io.aegisops.commander;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.StepStatus;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole saga in the real app, with the DEMO simulated shield and telemetry (aegis.demo.simulated-peers=true):
 * DDoS alert → plan → approve → the saga blocks the IPs, stops the chaos, verifies → RESOLVED, post-mortem written.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "aegis.demo.simulated-peers=true",
        "aegis.demo.simulated-latency-ms=0",
        "aegis.saga.verify.interval-ms=0",
        "aegis.saga.retry-delay-ms=0",
        "aegis.events.enabled=false",
        "aegisops.security.jwt.secret=a-test-secret-that-is-at-least-32-bytes-long"})                     // no Kafka in this test
@Testcontainers
class SagaDemoModeTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    CommanderModule commander;

    @Test
    void approve_runsTheSagaInTheBackground_untilResolved() throws InterruptedException {
        Incident waiting = commander.openIncident(new AnomalyAlert("an-saga-app", "web-01", AnomalyType.DDOS,
                Severity.CRITICAL, Instant.parse("2026-11-09T14:03:12Z"), "rps_per_ip", 2400, 500,
                List.of("203.0.113.7", "203.0.113.8", "203.0.113.9")));
        assertThat(waiting.status()).isEqualTo(IncidentStatus.AWAITING_APPROVAL);

        commander.approve(waiting.id(), "alice.sre");

        Incident done = waitUntilClosed(waiting.id());
        assertThat(done.status()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(commander.listSteps(waiting.id())).extracting(RemediationStep::status).containsOnly(StepStatus.DONE);
        assertThat(commander.getPostmortem(waiting.id()).markdown()).contains("RESOLVED", "RB-01", "203.0.113.9");
    }

    /** The saga runs in the background: poll for at most 20 s. */
    private Incident waitUntilClosed(UUID id) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            Incident incident = commander.getIncident(id);
            if (incident.isClosed()) {
                return incident;
            }
            Thread.sleep(100);
        }
        return commander.getIncident(id);
    }
}
