package io.aegisops.commander;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole commander app on a real PostgreSQL (Docker must be running): Spring starts, Flyway creates the 6 tables,
 * Hibernate validates the entities, and the facade works end to end (service-impl → dal-jpa → PostgreSQL).
 * Catches wiring mistakes (missing bean, bad config) as soon as a new pyramid layer is added to the app.
 */
// No Kafka, no shield / telemetry in this test: the listener and the saga stay off.
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "aegis.saga.enabled=false", "aegis.events.enabled=false",
        "aegisops.security.jwt.secret=a-test-secret-that-is-at-least-32-bytes-long"})
@Testcontainers
class CommanderApplicationTest {

    /** Same image as deploy/docker-compose.yml. */
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    CommanderModule commander;   // by its interface, as ws-rest and ws-kafka will ask for it

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void contextLoads_andFlywayCreatedTheSixTables() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class);
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name",
                String.class);

        assertThat(applied).isEqualTo(6);                     // V1..V6 (V6: runbook_chunk, pgvector, for the RAG)
        assertThat(tables).contains("incident", "remediation_step", "runbook", "ai_decision", "postmortem", "runbook_chunk");
    }

    @Test
    void theBuiltInRunbooksAreLoaded() {
        assertThat(commander.listRunbooks()).extracting(Runbook::code).containsExactly("RB-01", "RB-02", "RB-03", "RB-04");
        assertThat(commander.getRunbook("RB-01").title()).isEqualTo("DDoS mitigation");
    }

    /** Commander's part of the DDoS scenario, from the alert to the human decision, on the real stack. */
    @Test
    void ddosAlert_isPlannedWithRb01_waitsForAHuman_thenApproved() {
        AnomalyAlert alert = new AnomalyAlert("an-app-ddos", "web-01", AnomalyType.DDOS, Severity.CRITICAL,
                Instant.parse("2026-11-09T14:03:12Z"), "rps_per_ip", 2400, 500,
                List.of("203.0.113.7", "203.0.113.8", "203.0.113.9"));

        Incident opened = commander.openIncident(alert);
        Incident again = commander.openIncident(alert);                      // same alert twice: same incident

        assertThat(again.id()).isEqualTo(opened.id());
        assertThat(opened.status()).isEqualTo(IncidentStatus.AWAITING_APPROVAL);
        assertThat(commander.getDecision(opened.id())).get().satisfies(decision -> {
            assertThat(decision.runbookId()).isEqualTo("RB-01");
            assertThat(decision.model()).isEqualTo("rules");
            assertThat(decision.fallbackUsed()).isTrue();
        });
        assertThat(commander.listSteps(opened.id())).extracting(RemediationStep::action).containsExactly(
                ActionType.BLOCK_IP, ActionType.BLOCK_IP, ActionType.BLOCK_IP, ActionType.STOP_CHAOS, ActionType.VERIFY);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM incident WHERE anomaly_id = 'an-app-ddos'", Integer.class))
                .isEqualTo(1);

        assertThat(commander.approve(opened.id(), "alice.sre").status()).isEqualTo(IncidentStatus.REMEDIATING);
    }
}
