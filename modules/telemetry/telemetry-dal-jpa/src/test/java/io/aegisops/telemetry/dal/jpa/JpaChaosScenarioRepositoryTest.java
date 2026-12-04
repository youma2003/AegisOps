package io.aegisops.telemetry.dal.jpa;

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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaChaosScenarioRepository.class, JpaServerRepository.class})
@Testcontainers
class JpaChaosScenarioRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    JpaChaosScenarioRepository repository;

    @Autowired
    JpaServerRepository servers;   // only to create the servers that scenarios target (foreign key)

    @Autowired
    TestEntityManager em;

    @Test
    void ddosScenario_roundTripsAllFields_includingAttackerIps() {
        Server web = storedServer("web-01");
        ChaosScenario ddos = new ChaosScenario(UUID.randomUUID(), "DDoS on web-01", ChaosType.DDOS_FLOOD,
                0.8, 60, web.id(), List.of("203.0.113.7", "198.51.100.23"));

        repository.save(ddos);
        flushAndClear();

        assertThat(repository.findById(ddos.id())).contains(ddos);
        assertThat(repository.findByName("DDoS on web-01")).contains(ddos);
        assertThat(repository.existsByName("DDoS on web-01")).isTrue();
        assertThat(repository.existsByName("nope")).isFalse();
        assertThat(repository.findAll()).containsExactly(ddos);
    }

    @Test
    void nonDdosScenario_storesEmptyArray() {
        Server web = storedServer("web-02");
        ChaosScenario spike = scenario("CPU spike on web-02", web);

        repository.save(spike);
        flushAndClear();

        assertThat(repository.findById(spike.id()))
                .hasValueSatisfying(s -> assertThat(s.attackerIps()).isEmpty());
        assertThat(column("cardinality(attacker_ips)", spike.id())).isEqualTo(0);
    }

    @Test
    void saveExisting_updatesFields_bumpsVersion_keepsCreatedAt() {
        Server web = storedServer("web-03");
        ChaosScenario spike = scenario("CPU spike on web-03", web);
        repository.save(spike);
        flushAndClear();
        Object createdAtBefore = column("created_at", spike.id());
        assertThat(version(spike.id())).isZero();

        ChaosScenario stronger = new ChaosScenario(spike.id(), spike.name(), spike.type(),
                0.9, 120, spike.targetServerId(), List.of());
        repository.save(stronger);
        flushAndClear();

        assertThat(repository.findById(spike.id())).contains(stronger);
        assertThat(version(spike.id())).isEqualTo(1L);
        assertThat(column("created_at", spike.id())).isEqualTo(createdAtBefore);
    }

    @Test
    void findByTargetServerId_returnsOnlyThatServersScenarios() {
        Server web = storedServer("web-04");
        Server db = storedServer("db-04");
        ChaosScenario onWeb = scenario("CPU spike on web-04", web);
        ChaosScenario onDb = scenario("CPU spike on db-04", db);
        repository.save(onWeb);
        repository.save(onDb);
        flushAndClear();

        assertThat(repository.findByTargetServerId(web.id())).containsExactly(onWeb);
        assertThat(repository.findByTargetServerId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void duplicateName_isRejectedByDatabase() {
        Server web = storedServer("web-05");
        repository.save(scenario("Same name", web));
        flushAndClear();

        assertThatThrownBy(() -> {
            repository.save(scenario("Same name", web));   // new id, same name
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deletingATargetedServer_isRejectedByDatabase() {
        Server web = storedServer("web-06");
        repository.save(scenario("CPU spike on web-06", web));
        flushAndClear();

        assertThatThrownBy(() -> {
            servers.deleteById(web.id());   // ON DELETE RESTRICT: scenarios must be removed first
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deleteById_removes_andUnknownIdIsNoOp() {
        Server web = storedServer("web-07");
        ChaosScenario spike = scenario("CPU spike on web-07", web);
        repository.save(spike);
        flushAndClear();

        repository.deleteById(spike.id());
        repository.deleteById(UUID.randomUUID());   // must not throw
        flushAndClear();

        assertThat(repository.findById(spike.id())).isEmpty();
    }

    // --- helpers ---

    /** Creates and stores a server, because a scenario must target a server that exists. */
    private Server storedServer(String key) {
        Server server = new Server(UUID.randomUUID(), key, "Server " + key, "eu-west-1a", ServerStatus.UP, 20.0, 35.0);
        servers.save(server);
        return server;
    }

    /** A CPU_SPIKE scenario: no attacker IPs. */
    private static ChaosScenario scenario(String name, Server target) {
        return new ChaosScenario(UUID.randomUUID(), name, ChaosType.CPU_SPIKE, 0.5, 30, target.id(), List.of());
    }

    /** Push pending SQL to Postgres, then forget cached entities so the next read really hits the DB. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private Object column(String expression, UUID id) {
        return em.getEntityManager()
                .createNativeQuery("select " + expression + " from chaos_scenario where id = ?1")
                .setParameter(1, id)
                .getSingleResult();
    }

    private long version(UUID id) {
        return ((Number) column("version", id)).longValue();
    }
}