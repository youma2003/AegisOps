package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AnomalyRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JpaAnomalyRecordRepository against PostgreSQL (table anomaly_record). */
class JpaAnomalyRecordRepositoryTest extends PostgresJpaTest {

    @Autowired
    JpaAnomalyRecordRepository repository;

    @Test
    void saveThenFindByAnomalyId_returnsSameRecord() {
        AnomalyRecord anomaly = detected("an-5521", "web-01", T0);

        repository.save(anomaly);
        flushAndClear();

        assertThat(repository.findByAnomalyId("an-5521")).contains(anomaly);
        assertThat(repository.findById(anomaly.id())).contains(anomaly);
        assertThat(repository.findByAnomalyId("an-unknown")).isEmpty();
    }

    @Test
    void resolve_updatesSameRow() {
        AnomalyRecord anomaly = detected("an-1", "web-01", T0);
        repository.save(anomaly);
        flushAndClear();

        AnomalyRecord resolved = anomaly.resolve(T0.plusSeconds(90));
        repository.save(resolved);
        flushAndClear();

        assertThat(repository.findById(anomaly.id())).contains(resolved);
        assertThat(column("anomaly_record", anomaly.id(), "version", Long.class)).isEqualTo(1L);
    }

    @Test
    void sameAnomalyIdTwice_isRejectedByTheDatabase() {
        repository.save(detected("an-dup", "web-01", T0));

        assertThatThrownBy(() -> repository.save(detected("an-dup", "web-01", T0.plusSeconds(1))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findActiveByServerKey_skipsResolvedAndOtherServers_newestFirst() {
        AnomalyRecord older = detected("an-a", "web-01", T0);
        AnomalyRecord newer = detected("an-b", "web-01", T0.plusSeconds(60));
        AnomalyRecord closed = detected("an-c", "web-01", T0.plusSeconds(30)).resolve(T0.plusSeconds(40));
        AnomalyRecord otherServer = detected("an-d", "db-01", T0);
        repository.save(older);
        repository.save(newer);
        repository.save(closed);
        repository.save(otherServer);
        flushAndClear();

        assertThat(repository.findActiveByServerKey("web-01")).containsExactly(newer, older);
        assertThat(repository.findActiveByServerKey("db-01")).containsExactly(otherServer);
        assertThat(repository.findActiveByServerKey("unknown")).isEmpty();
    }

    @Test
    void suspectIps_keepTheirOrder() {
        AnomalyRecord anomaly = detected("an-ips", "web-01", T0, "203.0.113.9", "198.51.100.1", "2001:db8::7");

        repository.save(anomaly);
        flushAndClear();

        assertThat(repository.findById(anomaly.id()).orElseThrow().suspectIps())
                .containsExactly("203.0.113.9", "198.51.100.1", "2001:db8::7");
    }

    @Test
    void countBySuspectIpSince_countsEachAnomalyOnce_inTheWindow() {
        String ip = "203.0.113.50";
        repository.save(detected("an-old", "web-01", T0, ip));                          // before the window
        repository.save(detected("an-1", "web-01", T0.plusSeconds(100), ip, ip));      // listed twice: counted once
        repository.save(detected("an-2", "db-01", T0.plusSeconds(200), "198.51.100.9", ip));
        repository.save(detected("an-other", "web-01", T0.plusSeconds(300), "198.51.100.9"));
        flushAndClear();

        assertThat(repository.countBySuspectIpSince(ip, T0.plusSeconds(50))).isEqualTo(2);
        assertThat(repository.countBySuspectIpSince(ip, T0)).isEqualTo(3);
        assertThat(repository.countBySuspectIpSince("192.0.2.1", T0)).isZero();
    }

    @Test
    void search_byServerAndFrom_includesResolved_pagesNewestFirst() {
        AnomalyRecord old = repository.save(detected("an-1", "web-01", T0, "203.0.113.7"));
        AnomalyRecord closed = repository.save(
                detected("an-2", "web-01", T0.plusSeconds(60)).resolve(T0.plusSeconds(90)));
        AnomalyRecord recent = repository.save(detected("an-3", "web-01", T0.plusSeconds(120)));
        AnomalyRecord other = repository.save(detected("an-4", "db-01", T0.plusSeconds(30)));
        flushAndClear();

        assertThat(repository.search("web-01", null, PageQuery.first(10)).items())
                .containsExactly(recent, closed, old);
        assertThat(repository.search("web-01", T0.plusSeconds(60), PageQuery.first(10)).items())
                .containsExactly(recent, closed);
        assertThat(repository.search(null, null, PageQuery.first(10)).items())
                .containsExactly(recent, closed, other, old);
        assertThat(repository.search(null, null, new PageQuery(1, 2)).items()).containsExactly(other, old);
        assertThat(repository.search("web-01", null, PageQuery.first(10)).items().get(2).suspectIps())
                .containsExactly("203.0.113.7");
    }

    private static AnomalyRecord detected(String anomalyId, String serverKey, Instant at, String... suspectIps) {
        return new AnomalyRecord(UUID.randomUUID(), anomalyId, serverKey, AnomalyType.DDOS, Severity.CRITICAL,
                812.5, 500, List.of(suspectIps), at, null);
    }
}
