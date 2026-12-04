package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.StepStatus;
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
 * Runs JpaRemediationStepRepository against a real PostgreSQL (Docker must be running): Flyway applies V1 then V2,
 * and Hibernate checks that the entities match the tables (ddl-auto=validate).
 * A step needs a stored incident (foreign key), so each test stores one first.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaIncidentRepository.class, JpaRemediationStepRepository.class})
@Testcontainers
class JpaRemediationStepRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    private static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z");

    @Autowired
    JpaIncidentRepository incidents;

    @Autowired
    JpaRemediationStepRepository steps;

    @Autowired
    TestEntityManager em;

    @Test
    void findByIncidentId_returnsTheStepsInOrder() {
        Incident incident = storedIncident("an-order");
        RemediationStep second = RemediationStep.planned(incident.id(), 2, ActionType.VERIFY, "web-01");
        RemediationStep first = RemediationStep.planned(incident.id(), 1, ActionType.BLOCK_IP, "203.0.113.7");

        steps.save(second);                 // stored out of order on purpose
        steps.save(first);
        flushAndClear();

        assertThat(steps.findByIncidentId(incident.id())).containsExactly(first, second);
    }

    @Test
    void planWithoutSteps_isAnEmptyList() {
        Incident incident = storedIncident("an-no-plan");

        assertThat(steps.findByIncidentId(incident.id())).isEmpty();
    }

    @Test
    void sagaProgress_updatesStatusAndAttemptsInPlace() {
        Incident incident = storedIncident("an-saga");
        RemediationStep pending = RemediationStep.planned(incident.id(), 1, ActionType.BLOCK_IP, "203.0.113.7");
        steps.save(pending);
        flushAndClear();
        Instant createdAt = column(pending, "created_at", Instant.class);

        RemediationStep running = pending.withStatus(StepStatus.RUNNING);
        steps.save(running);
        RemediationStep retried = running.withAttempt();
        steps.save(retried);
        RemediationStep done = retried.withStatus(StepStatus.DONE);
        steps.save(done);
        flushAndClear();

        assertThat(steps.findByIncidentId(incident.id())).containsExactly(done);
        assertThat(done.attempts()).isEqualTo(1);
        assertThat(column(pending, "created_at", Instant.class)).isEqualTo(createdAt);
        assertThat(column(pending, "version", Long.class)).isEqualTo(3L);   // 3 updates after the insert
    }

    @Test
    void findByIdempotencyKey_findsTheStep() {
        Incident incident = storedIncident("an-key");
        RemediationStep step = RemediationStep.planned(incident.id(), 1, ActionType.ISOLATE, "web-01");
        steps.save(step);
        flushAndClear();

        assertThat(steps.findByIdempotencyKey(step.idempotencyKey())).contains(step);
        assertThat(steps.findByIdempotencyKey("unknown-key")).isEmpty();
    }

    @Test
    void compensation_isStoredAndReadBack() {
        Incident incident = storedIncident("an-comp");
        RemediationStep block = RemediationStep.planned(incident.id(), 1, ActionType.BLOCK_IP, "203.0.113.7");
        RemediationStep verify = RemediationStep.planned(incident.id(), 2, ActionType.VERIFY, "web-01");
        steps.save(block);
        steps.save(verify);
        flushAndClear();

        var found = steps.findByIncidentId(incident.id());
        assertThat(found.get(0).compensationAction()).isEqualTo(ActionType.UNBLOCK_IP);
        assertThat(found.get(1).compensationAction()).isNull();
        assertThat(found.get(0).needsCompensation()).isFalse();   // only a DONE step needs to be undone
    }

    @Test
    void stepOfUnknownIncident_isRejected() {
        RemediationStep orphan = RemediationStep.planned(UUID.randomUUID(), 1, ActionType.VERIFY, "web-01");

        assertThatThrownBy(() -> steps.save(orphan)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void samePositionTwice_isRejected() {
        Incident incident = storedIncident("an-dup-order");
        steps.save(RemediationStep.planned(incident.id(), 1, ActionType.VERIFY, "web-01"));

        RemediationStep sameOrder = RemediationStep.planned(incident.id(), 1, ActionType.RESTART, "web-01");
        assertThatThrownBy(() -> steps.save(sameOrder)).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- helpers ----

    private Incident storedIncident(String anomalyId) {
        return incidents.save(Incident.open(anomalyId, "web-01", AnomalyType.DDOS, Severity.CRITICAL,
                T0.truncatedTo(ChronoUnit.MICROS)));
    }

    /** Writes pending changes to the database and empties the JPA cache, so the next read really hits PostgreSQL. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    /** Reads one technical column (created_at, version) that the domain record does not carry. */
    private <T> T column(RemediationStep step, String column, Class<T> type) {
        Object value = em.getEntityManager()
                .createNativeQuery("SELECT " + column + " FROM remediation_step WHERE id = :id")
                .setParameter("id", step.id())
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
