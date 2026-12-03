package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaServerRepository.class)
@Testcontainers
class JpaServerRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    JpaServerRepository repository;

    @Autowired
    TestEntityManager em;

    @Test
    void saveThenFindById_returnsSameServer() {
        Server server = server("web-01");

        repository.save(server);
        flushAndClear();

        assertThat(repository.findById(server.id())).contains(server);
    }

    @Test
    void findByKey_and_existsByKey() {
        Server server = server("db-01");
        repository.save(server);
        flushAndClear();

        assertThat(repository.findByKey("db-01")).contains(server);
        assertThat(repository.existsByKey("db-01")).isTrue();
        assertThat(repository.existsByKey("nope-01")).isFalse();
        assertThat(repository.findAll()).containsExactly(server);
    }

    @Test
    void saveExisting_updatesFields_bumpsVersion_keepsCreatedAt() {
        Server server = server("web-02");
        repository.save(server);
        flushAndClear();
        Object createdAtBefore = column("created_at", server.id());
        assertThat(version(server.id())).isZero();

        repository.save(server.withStatus(ServerStatus.DEGRADED));
        flushAndClear();

        assertThat(repository.findById(server.id()))
                .hasValueSatisfying(s -> assertThat(s.status()).isEqualTo(ServerStatus.DEGRADED));
        assertThat(version(server.id())).isEqualTo(1L);
        assertThat(column("created_at", server.id())).isEqualTo(createdAtBefore);
    }

    @Test
    void duplicateKey_isRejectedByDatabase() {
        repository.save(server("web-03"));
        flushAndClear();

        assertThatThrownBy(() -> {
            repository.save(server("web-03"));   // new id, same key
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deleteById_removes_andUnknownIdIsNoOp() {
        Server server = server("web-04");
        repository.save(server);
        flushAndClear();

        repository.deleteById(server.id());
        repository.deleteById(UUID.randomUUID());   // must not throw
        flushAndClear();

        assertThat(repository.findById(server.id())).isEmpty();
    }

    // --- helpers ---

    private static Server server(String key) {
        return new Server(UUID.randomUUID(), key, "Server " + key, "eu-west-1a", ServerStatus.UP, 20.0, 35.0);
    }

    /** Push pending SQL to Postgres, then forget cached entities so the next read really hits the DB. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private Object column(String column, UUID id) {
        return em.getEntityManager()
                .createNativeQuery("select " + column + " from server where id = ?1")
                .setParameter(1, id)
                .getSingleResult();
    }

    private long version(UUID id) {
        return ((Number) column("version", id)).longValue();
    }
}