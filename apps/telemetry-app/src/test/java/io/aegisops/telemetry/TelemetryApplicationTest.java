package io.aegisops.telemetry;

import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.TelemetryModule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole telemetry app on a real PostgreSQL (Docker must be running): Spring starts, Flyway creates the 6 tables
 * and the demo fleet, Hibernate validates the entities, and the facade reads through every layer
 * (service-impl → dal-jpa → PostgreSQL). No probe and no Kafka here: the probe sync only logs, nothing is published.
 */
@SpringBootTest(properties = "aegis.probe.sync-initial-delay-ms=600000")
@Testcontainers
class TelemetryApplicationTest {

    /** Same image as deploy/docker-compose.yml. */
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired TelemetryModule telemetry;

    @Test
    void demoFleetAndCatalogue_throughTheFacade() {
        assertThat(telemetry.listServers()).extracting(ServerView::serverKey)
                .containsExactlyInAnyOrder("lb-01", "web-01", "web-02", "db-01");
        assertThat(telemetry.getServer("web-01").neighbours()).containsExactly("db-01", "lb-01");
        assertThat(telemetry.listChaosScenarios())
                .anySatisfy(s -> {
                    assertThat(s.name()).isEqualTo("DDoS on web-01");
                    assertThat(s.targetServerKey()).isEqualTo("web-01");
                    assertThat(s.attackerIps()).containsExactly("203.0.113.7", "198.51.100.23");
                });
    }
}
