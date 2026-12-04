package io.aegisops.shield.dal.jpa;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Base of the repository tests: a real PostgreSQL (Docker must be running). Flyway applies every migration (V1, V2, V3...), then
 * Hibernate checks that every entity matches its table (ddl-auto=validate). Each test runs in a transaction
 * that is rolled back at the end, so tests do not see each other's rows.
 * <p>
 * One container for every test class (started once, stopped by Testcontainers when the JVM exits), and the
 * same Spring context, because every subclass has the same configuration.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaThresholdRuleRepository.class, JpaAppUserRepository.class, JpaBlockedIpRepository.class,
        JpaAnomalyRecordRepository.class, JpaAuditEntryRepository.class, JpaProcessedRequestRepository.class})
abstract class PostgresJpaTest {

    /** Same image as deploy/docker-compose.yml. */
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    static {
        POSTGRES.start();
    }

    /** PostgreSQL keeps microseconds: test instants are whole seconds so a round trip gives equal records. */
    static final Instant T0 = Instant.parse("2026-11-09T14:03:12Z").truncatedTo(ChronoUnit.MICROS);

    @Autowired
    TestEntityManager em;

    /** Writes pending changes and empties the JPA cache, so the next read really hits PostgreSQL. */
    void flushAndClear() {
        em.flush();
        em.clear();
    }

    /** Reads one technical column (created_at, version) that the domain record does not carry. */
    <T> T column(String table, UUID id, String column, Class<T> type) {
        Object value = em.getEntityManager()
                .createNativeQuery("SELECT " + column + " FROM " + table + " WHERE id = :id")
                .setParameter("id", id)
                .getSingleResult();
        if (type == Instant.class && value instanceof OffsetDateTime odt) {
            return type.cast(odt.toInstant());
        }
        if (type == Long.class && value instanceof Number n) {
            return type.cast(n.longValue());
        }
        return type.cast(value);
    }
}
