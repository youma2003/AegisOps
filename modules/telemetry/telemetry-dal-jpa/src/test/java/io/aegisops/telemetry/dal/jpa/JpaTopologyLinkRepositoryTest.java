package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.LinkType;
import io.aegisops.telemetry.infra.Server;
import io.aegisops.telemetry.infra.ServerStatus;
import io.aegisops.telemetry.infra.TopologyLink;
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
@Import({JpaTopologyLinkRepository.class, JpaServerRepository.class})
@Testcontainers
class JpaTopologyLinkRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    JpaTopologyLinkRepository repository;

    @Autowired
    JpaServerRepository servers;   // only to create the servers that links point to (foreign keys)

    @Autowired
    TestEntityManager em;

    @Test
    void saveThenFind_byId_andByServerId_fromBothEnds() {
        Server web = storedServer("web-01");
        Server db = storedServer("db-01");
        Server cache = storedServer("cache-01");
        TopologyLink webToDb = link(web, db, LinkType.DB);
        TopologyLink webToCache = link(web, cache, LinkType.CACHE);

        repository.save(webToDb);
        repository.save(webToCache);
        flushAndClear();

        assertThat(repository.findById(webToDb.id())).contains(webToDb);
        assertThat(repository.findByServerId(web.id())).containsExactlyInAnyOrder(webToDb, webToCache); // "from" end
        assertThat(repository.findByServerId(db.id())).containsExactly(webToDb);                        // "to" end
        assertThat(repository.findAll()).containsExactlyInAnyOrder(webToDb, webToCache);
    }

    @Test
    void exists_matchesOnlyTheExactLink() {
        Server web = storedServer("web-02");
        Server db = storedServer("db-02");
        repository.save(link(web, db, LinkType.DB));
        flushAndClear();

        assertThat(repository.exists(web.id(), db.id(), LinkType.DB)).isTrue();
        assertThat(repository.exists(web.id(), db.id(), LinkType.CACHE)).isFalse();   // other type
        assertThat(repository.exists(db.id(), web.id(), LinkType.DB)).isFalse();      // other direction
    }

    @Test
    void duplicateLink_isRejectedByDatabase() {
        Server web = storedServer("web-03");
        Server db = storedServer("db-03");
        repository.save(link(web, db, LinkType.DB));
        flushAndClear();

        assertThatThrownBy(() -> {
            repository.save(link(web, db, LinkType.DB));   // new id, same from/to/type
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void linkToUnknownServer_isRejectedByDatabase() {
        Server web = storedServer("web-04");
        flushAndClear();
        TopologyLink dangling = new TopologyLink(UUID.randomUUID(), web.id(), UUID.randomUUID(), LinkType.HTTP);

        assertThatThrownBy(() -> {
            repository.save(dangling);
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deletingALinkedServer_isRejectedByDatabase() {
        Server web = storedServer("web-05");
        Server db = storedServer("db-05");
        repository.save(link(web, db, LinkType.DB));
        flushAndClear();

        assertThatThrownBy(() -> {
            servers.deleteById(db.id());   // ON DELETE RESTRICT: links must be removed first
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void deleteById_removes_andUnknownIdIsNoOp() {
        Server web = storedServer("web-06");
        Server db = storedServer("db-06");
        TopologyLink link = link(web, db, LinkType.HTTP);
        repository.save(link);
        flushAndClear();

        repository.deleteById(link.id());
        repository.deleteById(UUID.randomUUID());   // must not throw
        flushAndClear();

        assertThat(repository.findById(link.id())).isEmpty();
        assertThat(repository.findByServerId(web.id())).isEmpty();
    }

    // --- helpers ---

    /** Creates and stores a server, because a link must point to servers that exist. */
    private Server storedServer(String key) {
        Server server = new Server(UUID.randomUUID(), key, "Server " + key, "eu-west-1a", ServerStatus.UP, 20.0, 35.0);
        servers.save(server);
        return server;
    }

    private static TopologyLink link(Server from, Server to, LinkType type) {
        return new TopologyLink(UUID.randomUUID(), from.id(), to.id(), type);
    }

    /** Push pending SQL to Postgres, then forget cached entities so the next read really hits the DB. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
