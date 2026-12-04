
package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.ServerStatusChange;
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

import static io.aegisops.telemetry.infra.ServerStatus.DOWN;
import static io.aegisops.telemetry.infra.ServerStatus.ISOLATED;
import static io.aegisops.telemetry.infra.ServerStatus.UP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaServerStatusHistoryRepository.class, JpaServerRepository.class})
@Testcontainers
class JpaServerStatusHistoryRepositoryTest {

    /** Fixed times: Postgres keeps microseconds only, so Instant.now() could fail equality after a round trip. */
    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);
    private static final Instant T2 = T0.plusSeconds(120);

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    JpaServerStatusHistoryRepository repository;

    @Autowired
    JpaServerRepository servers;   // only to create the servers that history lines belong to (foreign key)

    @Autowired
    TestEntityManager em;

    @Test
    void append_roundTripsAllFields_withAndWithoutIncident() {
        Server web = storedServer("web-01");
        UUID incident = UUID.randomUUID();
        ServerStatusChange isolated = change(web, UP, ISOLATED, incident, T0);
        ServerStatusChange manual = change(web, ISOLATED, UP, null, T1);

        repository.append(isolated);
        repository.append(manual);
        flushAndClear();

        assertThat(repository.findByServerId(web.id())).containsExactly(isolated, manual);
    }

    @Test
    void findByServerId_isOldestFirst_whateverTheAppendOrder() {
        Server web = storedServer("web-02");
        ServerStatusChange first = change(web, UP, DOWN, null, T0);
        ServerStatusChange second = change(web, DOWN, UP, null, T1);
        ServerStatusChange third = change(web, UP, ISOLATED, null, T2);

        repository.append(third);    // deliberately out of order
        repository.append(first);
        repository.append(second);
        flushAndClear();

        assertThat(repository.findByServerId(web.id())).containsExactly(first, second, third);
        assertThat(repository.findByServerId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void findByIncidentId_returnsChangesAcrossServers_oldestFirst() {
        Server web = storedServer("web-03");
        Server db = storedServer("db-03");
        UUID incident = UUID.randomUUID();
        ServerStatusChange onDb = change(db, UP, ISOLATED, incident, T1);
        ServerStatusChange onWeb = change(web, UP, ISOLATED, incident, T0);
        ServerStatusChange otherIncident = change(web, ISOLATED, UP, UUID.randomUUID(), T2);
        ServerStatusChange noIncident = change(db, ISOLATED, UP, null, T2);
        repository.append(onDb);
        repository.append(onWeb);
        repository.append(otherIncident);
        repository.append(noIncident);
        flushAndClear();

        assertThat(repository.findByIncidentId(incident)).containsExactly(onWeb, onDb);
        assertThat(repository.findByIncidentId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void appendingAnExistingId_failsInsteadOfOverwritingHistory() {
        Server web = storedServer("web-04");
        ServerStatusChange original = change(web, UP, DOWN, null, T0);
        repository.append(original);
        flushAndClear();

        ServerStatusChange forged = new ServerStatusChange(original.id(), web.id(), UP, ISOLATED, "rewritten", null, T1);

        // Persistable.isNew() = true -> persist -> INSERT -> primary key violation (a merge would have UPDATEd silently)
        assertThatThrownBy(() -> {
            repository.append(forged);
            em.flush();
        }).isInstanceOfAny(PersistenceException.class, DataIntegrityViolationException.class);
    }

    @Test
    void sameOldAndNewStatus_isRejectedByChangeCheck() {
        Server web = storedServer("web-05");
        flushAndClear();

        // The ServerStatusChange record refuses this, so raw SQL is the only way to reach the CHECK.
        assertThatThrownBy(() -> rawInsert(web.id(), "UP", "UP"))
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    void unknownStatus_isRejectedByStatusCheck() {
        Server web = storedServer("web-06");
        flushAndClear();

        assertThatThrownBy(() -> rawInsert(web.id(), "UP", "BROKEN"))
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    void deletingAServerWithHistory_isRejectedByDatabase() {
        Server web = storedServer("web-07");
        repository.append(change(web, UP, DOWN, null, T0));
        flushAndClear();

        assertThatThrownBy(() -> {
            servers.deleteById(web.id());   // ON DELETE RESTRICT: history must be removed first
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deleteByServerId_removesOnlyThatServersHistory_thenTheServerCanGo() {
        Server web = storedServer("web-08");
        Server db = storedServer("db-08");
        repository.append(change(web, UP, DOWN, null, T0));
        repository.append(change(web, DOWN, UP, null, T1));
        ServerStatusChange kept = change(db, UP, ISOLATED, null, T0);
        repository.append(kept);
        flushAndClear();

        repository.deleteByServerId(web.id());
        repository.deleteByServerId(UUID.randomUUID());   // unknown server: no-op
        flushAndClear();

        assertThat(repository.findByServerId(web.id())).isEmpty();
        assertThat(repository.findByServerId(db.id())).containsExactly(kept);

        servers.deleteById(web.id());   // the "remove server" order: history first, then the server
        flushAndClear();
        assertThat(servers.findById(web.id())).isEmpty();
    }

    // --- helpers ---

    /** Creates and stores a server, because a history line must belong to a server that exists. */
    private Server storedServer(String key) {
        Server server = new Server(UUID.randomUUID(), key, "Server " + key, "eu-west-1a", ServerStatus.UP, 20.0, 35.0);
        servers.save(server);
        return server;
    }

    private static ServerStatusChange change(Server server, ServerStatus from, ServerStatus to, UUID incidentId, Instant at) {
        return new ServerStatusChange(UUID.randomUUID(), server.id(), from, to, from + " -> " + to, incidentId, at);
    }

    /** Inserts a row with plain SQL, bypassing the domain record, to prove the database CHECKs on their own. */
    private void rawInsert(UUID serverId, String oldStatus, String newStatus) {
        em.getEntityManager()
                .createNativeQuery("insert into server_status_history (id, server_id, old_status, new_status, cause, changed_at) "
                        + "values (gen_random_uuid(), ?1, '" + oldStatus + "', '" + newStatus + "', 'raw', now())")
                .setParameter(1, serverId)
                .executeUpdate();
    }

    /** Push pending SQL to Postgres, then forget cached entities so the next read really hits the DB. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}