package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs JpaPostmortemRepository against a real PostgreSQL (Docker must be running), with Flyway and
 * ddl-auto=validate. A report needs a stored incident (foreign key), so each test stores one first.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaIncidentRepository.class, JpaPostmortemRepository.class})
@Testcontainers
class JpaPostmortemRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    private static final Instant T0 = Instant.parse("2026-11-09T14:10:00Z");

    @Autowired
    JpaIncidentRepository incidents;

    @Autowired
    JpaPostmortemRepository postmortems;

    @Autowired
    TestEntityManager em;

    @Test
    void saveThenFindByIncidentId_returnsSameReport() {
        Incident incident = storedIncident("an-pm");
        Postmortem report = report(incident, "# DDoS on web-01\n\nRoot cause: 3 IPs flooding the server.", T0);
        postmortems.save(report);
        flushAndClear();

        assertThat(postmortems.findByIncidentId(incident.id())).contains(report);
    }

    @Test
    void noReportYet_isEmpty() {
        Incident incident = storedIncident("an-no-pm");

        assertThat(postmortems.findByIncidentId(incident.id())).isEmpty();
    }

    @Test
    void longMarkdown_isStoredWhole() {
        Incident incident = storedIncident("an-long");
        String markdown = "# Timeline\n" + "- step done\n".repeat(2_000);   // ~24 000 characters: needs TEXT
        Postmortem report = report(incident, markdown, T0);
        postmortems.save(report);
        flushAndClear();

        assertThat(postmortems.findByIncidentId(incident.id()).orElseThrow().markdown()).isEqualTo(markdown);
    }

    @Test
    void regeneratingTheReport_replacesItInPlace() {
        Incident incident = storedIncident("an-regen");
        Postmortem first = report(incident, "# Draft", T0);
        postmortems.save(first);
        flushAndClear();

        Postmortem regenerated = new Postmortem(first.id(), incident.id(), "# Final report", T0.plusSeconds(60));
        postmortems.save(regenerated);
        flushAndClear();

        assertThat(postmortems.findByIncidentId(incident.id())).contains(regenerated);
    }

    @Test
    void secondReportForSameIncident_isRejected() {
        Incident incident = storedIncident("an-twice");
        postmortems.save(report(incident, "# One", T0));

        assertThatThrownBy(() -> postmortems.save(report(incident, "# Two", T0)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void reportOfUnknownIncident_isRejected() {
        Postmortem orphan = new Postmortem(UUID.randomUUID(), UUID.randomUUID(), "# Orphan", T0);

        assertThatThrownBy(() -> postmortems.save(orphan)).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- helpers ----

    private Incident storedIncident(String anomalyId) {
        return incidents.save(Incident.open(anomalyId, "web-01", AnomalyType.DDOS, Severity.CRITICAL, T0));
    }

    private static Postmortem report(Incident incident, String markdown, Instant generatedAt) {
        return new Postmortem(UUID.randomUUID(), incident.id(), markdown, generatedAt.truncatedTo(ChronoUnit.MICROS));
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
