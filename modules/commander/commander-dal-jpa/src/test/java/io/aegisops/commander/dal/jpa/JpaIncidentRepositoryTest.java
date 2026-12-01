package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs JpaIncidentRepository against a real PostgreSQL (Docker must be running): Flyway applies V1__init.sql,
 * then Hibernate checks that IncidentEntity matches the table (ddl-auto=validate).
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaIncidentRepository.class)
@Testcontainers
class JpaIncidentRepositoryTest {

    /** Same image as deploy/docker-compose.yml: commander_db will need pgvector for the runbook search. */
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    /** PostgreSQL keeps microseconds: test instants are truncated so a round trip gives equal records. */
    private static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z");

    @Autowired
    JpaIncidentRepository repository;

    @Autowired
    TestEntityManager em;

    @Test
    void saveThenFindById_returnsSameIncident() {
        Incident incident = open("an-1", T0);

        repository.save(incident);
        flushAndClear();

        assertThat(repository.findById(incident.id())).contains(incident);
    }

    @Test
    void saveAfterMoveTo_updatesSameRow_keepsCreatedAt_bumpsVersion() {
        Incident detected = open("an-2", T0);
        repository.save(detected);
        flushAndClear();
        Instant createdAt = column(detected, "created_at", Instant.class);

        Incident diagnosing = detected.moveTo(IncidentStatus.DIAGNOSING, T0.plusSeconds(5));
        repository.save(diagnosing);
        flushAndClear();

        assertThat(repository.findById(detected.id())).contains(diagnosing);
        assertThat(repository.findAll()).hasSize(1);
        assertThat(column(detected, "created_at", Instant.class)).isEqualTo(createdAt);
        assertThat(column(detected, "version", Long.class)).isEqualTo(1L);
    }

    @Test
    void findByAnomalyId_findsTheIncidentOfThatAlert() {
        Incident incident = open("an-5521", T0);
        repository.save(incident);
        flushAndClear();

        assertThat(repository.findByAnomalyId("an-5521")).contains(incident);
        assertThat(repository.findByAnomalyId("an-unknown")).isEmpty();
    }

    @Test
    void sameAnomalyTwice_isRejectedByTheDatabase() {
        repository.save(open("an-dup", T0));

        // A second incident (new id) for the same anomaly: the UNIQUE constraint refuses it, inside save().
        assertThatThrownBy(() -> repository.save(open("an-dup", T0.plusSeconds(1))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findAll_and_findByStatus_newestFirst() {
        Incident oldest = open("an-a", T0);
        Incident middle = open("an-b", T0.plusSeconds(60)).moveTo(IncidentStatus.DIAGNOSING, T0.plusSeconds(61));
        Incident newest = open("an-c", T0.plusSeconds(120));
        repository.save(oldest);
        repository.save(middle);
        repository.save(newest);
        flushAndClear();

        assertThat(repository.findAll()).containsExactly(newest, middle, oldest);
        assertThat(repository.findByStatus(IncidentStatus.DETECTED)).containsExactly(newest, oldest);
        assertThat(repository.findByStatus(IncidentStatus.DIAGNOSING)).containsExactly(middle);
        assertThat(repository.findByStatus(IncidentStatus.RESOLVED)).isEmpty();
    }

    @Test
    void closedIncident_keepsItsResolvedAt() {
        Instant t = T0;
        Incident resolved = open("an-closed", t)
                .moveTo(IncidentStatus.DIAGNOSING, t = t.plusSeconds(1))
                .moveTo(IncidentStatus.PLANNED, t = t.plusSeconds(1))
                .moveTo(IncidentStatus.REMEDIATING, t = t.plusSeconds(1))
                .moveTo(IncidentStatus.VERIFYING, t = t.plusSeconds(1))
                .moveTo(IncidentStatus.RESOLVED, t.plusSeconds(1));

        repository.save(resolved);
        flushAndClear();

        Incident found = repository.findById(resolved.id()).orElseThrow();
        assertThat(found.isClosed()).isTrue();
        assertThat(found.resolvedAt()).isEqualTo(resolved.resolvedAt());
    }

    // ---- helpers ----

    private static Incident open(String anomalyId, Instant at) {
        return Incident.open(anomalyId, "web-01", AnomalyType.DDOS, Severity.CRITICAL, at.truncatedTo(ChronoUnit.MICROS));
    }

    /** Writes pending changes to the database and empties the JPA cache, so the next read really hits PostgreSQL. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    /** Reads one technical column (created_at, version) that the domain record does not carry. */
    private <T> T column(Incident incident, String column, Class<T> type) {
        Object value = em.getEntityManager()
                .createNativeQuery("SELECT " + column + " FROM incident WHERE id = :id")
                .setParameter("id", incident.id())
                .getSingleResult();
        if (type == Instant.class && value instanceof java.time.OffsetDateTime odt) {
            return type.cast(odt.toInstant());
        }
        if (type == Long.class && value instanceof Number n) {
            return type.cast(n.longValue());
        }
        return type.cast(value);
    }
}
