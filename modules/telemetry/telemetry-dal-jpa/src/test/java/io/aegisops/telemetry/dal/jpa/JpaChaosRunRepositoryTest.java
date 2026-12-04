
package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.ChaosRun;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import io.aegisops.telemetry.infra.ChaosScenario;
import io.aegisops.telemetry.infra.ChaosType;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaChaosRunRepository.class, JpaChaosScenarioRepository.class, JpaServerRepository.class})
@Testcontainers
class JpaChaosRunRepositoryTest {

    /** Fixed times: Postgres keeps microseconds only, so Instant.now() could fail equality after a round trip. */
    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    JpaChaosRunRepository repository;

    @Autowired
    JpaChaosScenarioRepository scenarios;   // only to create the scenarios that runs belong to (foreign key)

    @Autowired
    JpaServerRepository servers;            // only because a scenario must target a server (foreign key)

    @Autowired
    TestEntityManager em;

    @Test
    void runningRun_roundTripsAllFields_andIsFoundAsActive() {
        ChaosScenario scenario = storedScenario("s1");
        ChaosRun run = ChaosRun.started(scenario.id(), "c-1", "alice", T0);

        repository.save(run);
        flushAndClear();

        assertThat(repository.findById(run.id())).contains(run);
        assertThat(repository.findAll()).containsExactly(run);
        assertThat(repository.findActiveByScenarioId(scenario.id())).contains(run);
        assertThat(repository.findActiveByChaosId("c-1")).contains(run);
        assertThat(version(run.id())).isZero();
    }

    @Test
    void endingARun_updatesStatusAndStoppedAt_bumpsVersion_andIsNoLongerActive() {
        ChaosScenario scenario = storedScenario("s2");
        ChaosRun run = ChaosRun.started(scenario.id(), "c-2", "alice", T0);
        repository.save(run);
        flushAndClear();

        ChaosRun stopped = run.end(ChaosRunStatus.STOPPED, T1);
        repository.save(stopped);
        flushAndClear();

        assertThat(repository.findById(run.id())).contains(stopped);
        assertThat(version(run.id())).isEqualTo(1L);
        assertThat(repository.findActiveByScenarioId(scenario.id())).isEmpty();
        assertThat(repository.findActiveByChaosId("c-2")).isEmpty();
        assertThat(repository.findByScenarioId(scenario.id())).containsExactly(stopped);
    }

    @Test
    void finishedRuns_doNotBlockANewRun_andChaosIdCanBeReused() {
        ChaosScenario scenario = storedScenario("s3");
        ChaosRun first = ChaosRun.started(scenario.id(), "c-3", "alice", T0);
        repository.save(first);
        flushAndClear();
        ChaosRun finished = first.end(ChaosRunStatus.FINISHED, T1);
        repository.save(finished);
        flushAndClear();   // the UPDATE must reach Postgres before the next INSERT (see Insight)

        ChaosRun second = ChaosRun.started(scenario.id(), "c-3", "bob", T1);
        repository.save(second);
        flushAndClear();

        assertThat(repository.findActiveByScenarioId(scenario.id())).contains(second);
        assertThat(repository.findActiveByChaosId("c-3")).contains(second);
        assertThat(repository.findByScenarioId(scenario.id())).containsExactlyInAnyOrder(finished, second);
    }

    @Test
    void findByScenarioId_returnsOnlyThatScenariosRuns() {
        ChaosScenario a = storedScenario("s4a");
        ChaosScenario b = storedScenario("s4b");
        ChaosRun onA = ChaosRun.started(a.id(), "c-4a", "alice", T0);
        ChaosRun onB = ChaosRun.started(b.id(), "c-4b", "alice", T0);
        repository.save(onA);
        repository.save(onB);
        flushAndClear();

        assertThat(repository.findByScenarioId(a.id())).containsExactly(onA);
        assertThat(repository.findByScenarioId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void secondRunningRunForSameScenario_isRejectedByDatabase() {
        ChaosScenario scenario = storedScenario("s5");
        repository.save(ChaosRun.started(scenario.id(), "c-5a", "alice", T0));
        flushAndClear();

        assertThatThrownBy(() -> {
            repository.save(ChaosRun.started(scenario.id(), "c-5b", "bob", T1));   // ux_chaos_run_active_scenario
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void sameChaosIdRunningTwice_isRejectedByDatabase() {
        ChaosScenario a = storedScenario("s6a");
        ChaosScenario b = storedScenario("s6b");
        repository.save(ChaosRun.started(a.id(), "c-6", "alice", T0));
        flushAndClear();

        assertThatThrownBy(() -> {
            repository.save(ChaosRun.started(b.id(), "c-6", "bob", T1));   // ux_chaos_run_active_chaos_id
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void runningRowWithStoppedAt_isRejectedByLifecycleCheck() {
        ChaosScenario scenario = storedScenario("s7");
        flushAndClear();

        // The ChaosRun record refuses this state, so raw SQL is the only way to reach the CHECK.
        assertThatThrownBy(() -> rawInsert(scenario.id(), "RUNNING", "2026-12-04 10:00:00Z", "2026-12-04 10:01:00Z"))
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    void stoppedBeforeStarted_isRejectedByTimesCheck() {
        ChaosScenario scenario = storedScenario("s8");
        flushAndClear();

        assertThatThrownBy(() -> rawInsert(scenario.id(), "STOPPED", "2026-12-04 10:01:00Z", "2026-12-04 10:00:00Z"))
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    void deletingAScenarioWithRuns_isRejectedByDatabase() {
        ChaosScenario scenario = storedScenario("s9");
        repository.save(ChaosRun.started(scenario.id(), "c-9", "alice", T0));
        flushAndClear();

        assertThatThrownBy(() -> {
            scenarios.deleteById(scenario.id());   // ON DELETE RESTRICT: runs must be removed first
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deleteById_removes_andUnknownIdIsNoOp() {
        ChaosScenario scenario = storedScenario("s10");
        ChaosRun run = ChaosRun.started(scenario.id(), "c-10", "alice", T0);
        repository.save(run);
        flushAndClear();

        repository.deleteById(run.id());
        repository.deleteById(UUID.randomUUID());   // must not throw
        flushAndClear();

        assertThat(repository.findById(run.id())).isEmpty();
    }

    // --- helpers ---

    /** Stores a server and a CPU_SPIKE scenario on it, because a run must belong to a scenario that exists. */
    private ChaosScenario storedScenario(String key) {
        Server server = new Server(UUID.randomUUID(), "srv-" + key, "Server " + key, "eu-west-1a", ServerStatus.UP, 20.0, 35.0);
        servers.save(server);
        ChaosScenario scenario = new ChaosScenario(UUID.randomUUID(), "CPU spike " + key, ChaosType.CPU_SPIKE,
                0.5, 30, server.id(), List.of());
        scenarios.save(scenario);
        return scenario;
    }

    /** Inserts a row with plain SQL, bypassing the domain record, to prove the database CHECKs on their own. */
    private void rawInsert(UUID scenarioId, String status, String startedAt, String stoppedAt) {
        em.getEntityManager()
                .createNativeQuery("insert into chaos_run (id, scenario_id, chaos_id, status, started_by, started_at, stopped_at) "
                        + "values (gen_random_uuid(), ?1, 'c-raw', '" + status + "', 'tester', "
                        + "timestamptz '" + startedAt + "', timestamptz '" + stoppedAt + "')")
                .setParameter(1, scenarioId)
                .executeUpdate();
    }

    /** Push pending SQL to Postgres, then forget cached entities so the next read really hits the DB. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private long version(UUID id) {
        return ((Number) em.getEntityManager()
                .createNativeQuery("select version from chaos_run where id = ?1")
                .setParameter(1, id)
                .getSingleResult()).longValue();
    }
}
