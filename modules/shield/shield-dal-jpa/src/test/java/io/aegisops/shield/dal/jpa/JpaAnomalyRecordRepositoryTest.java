package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AnomalyRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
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

    private static AnomalyRecord detected(String anomalyId, String serverKey, Instant at) {
        return new AnomalyRecord(UUID.randomUUID(), anomalyId, serverKey, AnomalyType.DDOS, Severity.CRITICAL,
                812.5, 500, at, null);
    }
}
