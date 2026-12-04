package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.Runbook;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs JpaRunbookRepository against a real PostgreSQL (Docker must be running), with Flyway and ddl-auto=validate. */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaRunbookRepository.class)
@Testcontainers
class JpaRunbookRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    JpaRunbookRepository repository;

    @Autowired
    TestEntityManager em;

    @Test
    void saveThenFindByCode_returnsSameRunbook() {
        Runbook ddos = runbook("RB-01", "DDoS mitigation");
        repository.save(ddos);
        flushAndClear();

        assertThat(repository.findByCode("RB-01")).contains(ddos);
        assertThat(repository.findByCode("RB-99")).isEmpty();
    }

    @Test
    void existsByCode() {
        repository.save(runbook("RB-02", "Memory leak"));
        flushAndClear();

        assertThat(repository.existsByCode("RB-02")).isTrue();
        assertThat(repository.existsByCode("RB-03")).isFalse();
    }

    @Test
    void findAll_isOrderedByCode() {
        Runbook rb3 = runbook("RB-03", "CPU saturation");
        Runbook rb1 = runbook("RB-01", "DDoS mitigation");
        Runbook rb2 = runbook("RB-02", "Memory leak");
        repository.save(rb3);
        repository.save(rb1);
        repository.save(rb2);
        flushAndClear();

        assertThat(repository.findAll()).containsExactly(rb1, rb2, rb3);
    }

    @Test
    void editingARunbook_updatesTheSameRow() {
        Runbook original = runbook("RB-04", "Server down");
        repository.save(original);
        flushAndClear();

        Runbook edited = new Runbook(original.id(), "RB-04", "Server down (v2)", "1. RESTART  2. VERIFY status UP");
        repository.save(edited);
        flushAndClear();

        assertThat(repository.findAll()).containsExactly(edited);
    }

    @Test
    void sameCodeTwice_isRejected() {
        repository.save(runbook("RB-05", "First"));

        assertThatThrownBy(() -> repository.save(runbook("RB-05", "Second")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- helpers ----

    private static Runbook runbook(String code, String title) {
        return new Runbook(UUID.randomUUID(), code, title, "1. BLOCK_IP each suspect  2. VERIFY rps < threshold");
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
