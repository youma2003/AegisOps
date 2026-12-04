package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ProcessedRequest;
import io.aegisops.telemetry.infra.RemediationOperation;
import jakarta.persistence.PersistenceException;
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

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaProcessedRequestRepository.class)
@Testcontainers
class JpaProcessedRequestRepositoryTest {

    /** Fixed time: Postgres keeps microseconds only, so Instant.now() could fail equality after a round trip. */
    private static final Instant T0 = Instant.parse("2026-12-04T10:01:00Z");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    JpaProcessedRequestRepository repository;

    @Autowired
    TestEntityManager em;

    @Test
    void append_roundTripsAllFields_andIsFoundByKey() {
        ProcessedRequest isolated = request("inc-77-1", RemediationOperation.ISOLATE, true);

        repository.append(isolated);
        flushAndClear();

        assertThat(repository.findByKey("inc-77-1")).contains(isolated);
        assertThat(repository.findByKey("unknown")).isEmpty();
    }

    @Test
    void aFailedOutcome_isStoredToo() {
        ProcessedRequest refused = request("inc-78-1", RemediationOperation.RESTART, false);

        repository.append(refused);
        flushAndClear();

        assertThat(repository.findByKey("inc-78-1"))
                .hasValueSatisfying(r -> assertThat(r.success()).isFalse());
    }

    @Test
    void appendingAnExistingKey_failsInsteadOfOverwritingTheFirstOutcome() {
        repository.append(request("inc-79-1", RemediationOperation.ISOLATE, true));
        flushAndClear();

        assertThatThrownBy(() -> {
            repository.append(request("inc-79-1", RemediationOperation.ISOLATE, false));
            em.flush();
        }).isInstanceOfAny(PersistenceException.class, DataIntegrityViolationException.class);
    }

    @Test
    void unknownOperation_isRejectedByCheck() {
        assertThatThrownBy(() -> em.getEntityManager()
                .createNativeQuery("insert into processed_request values "
                        + "('raw-1', 'DELETE', 'web-01', true, 'raw', gen_random_uuid(), now())")
                .executeUpdate())
                .isInstanceOf(PersistenceException.class);
    }

    private static ProcessedRequest request(String key, RemediationOperation operation, boolean success) {
        return new ProcessedRequest(key, operation, "web-01", success,
                success ? "web-01 " + operation : "probe refused " + operation, UUID.randomUUID(), T0);
    }

    /** Push pending SQL to Postgres, then forget cached entities so the next read really hits the DB. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
