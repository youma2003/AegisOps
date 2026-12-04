package io.aegisops.commander;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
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
 * The whole commander app on a real PostgreSQL (Docker must be running): Spring starts, Flyway creates the 5 tables,
 * Hibernate validates the entities, and the facade works end to end (service-impl → dal-jpa → PostgreSQL).
 * Catches wiring mistakes (missing bean, bad config) as soon as a new pyramid layer is added to the app.
 */
@SpringBootTest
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
    void contextLoads_andFlywayCreatedTheFiveTables() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class);
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name",
                String.class);

        assertThat(applied).isEqualTo(5);
        assertThat(tables).contains("incident", "remediation_step", "runbook", "ai_decision", "postmortem");
    }

    @Test
    void theFacadeWorksEndToEnd_fromServiceToPostgres() {
        AnomalyAlert alert = new AnomalyAlert("an-app-test", "web-01", AnomalyType.DDOS, Severity.CRITICAL,
                Instant.parse("2026-11-09T14:03:12Z"), "rps_per_ip", 812, 500, List.of("203.0.113.7"));

        Incident opened = commander.openIncident(alert);
        Incident again = commander.openIncident(alert);                      // same alert twice: same incident
        Runbook runbook = commander.createRunbook("RB-01", "DDoS mitigation", "1. BLOCK_IP  2. VERIFY", "admin");

        assertThat(again.id()).isEqualTo(opened.id());
        assertThat(commander.getIncident(opened.id()).status()).isEqualTo(IncidentStatus.DETECTED);
        assertThat(commander.getRunbook("RB-01")).isEqualTo(runbook);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM incident WHERE anomaly_id = 'an-app-test'", Integer.class))
                .isEqualTo(1);
    }
}
