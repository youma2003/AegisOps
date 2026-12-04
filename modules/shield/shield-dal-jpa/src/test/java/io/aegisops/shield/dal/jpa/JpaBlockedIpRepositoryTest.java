package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** JpaBlockedIpRepository against PostgreSQL (table blocked_ip). */
class JpaBlockedIpRepositoryTest extends PostgresJpaTest {

    @Autowired
    JpaBlockedIpRepository repository;

    @Test
    void saveThenFindById_returnsSameBlock() {
        BlockedIp ai = BlockedIp.of("203.0.113.7", "web-01", "DDoS from this IP", BlockSource.AI, "inc-42", T0, 60);
        BlockedIp manual = BlockedIp.of("2001:db8::1", null, "scanner", BlockSource.MANUAL, null, T0, 0);

        repository.save(ai);
        repository.save(manual);
        flushAndClear();

        assertThat(repository.findById(ai.id())).contains(ai);
        assertThat(repository.findById(manual.id())).contains(manual);
    }

    @Test
    void findActive_skipsExpiredBlocks_newestFirst() {
        BlockedIp permanent = manual("198.51.100.1", T0, 0);
        BlockedIp oneHour = manual("198.51.100.2", T0.plusSeconds(10), 60);
        BlockedIp oneMinute = manual("198.51.100.3", T0.plusSeconds(20), 1);
        repository.save(permanent);
        repository.save(oneHour);
        repository.save(oneMinute);
        flushAndClear();

        Instant fiveMinutesLater = T0.plusSeconds(300);
        assertThat(repository.findActive(T0.plusSeconds(30))).containsExactly(oneMinute, oneHour, permanent);
        assertThat(repository.findActive(fiveMinutesLater)).containsExactly(oneHour, permanent);
    }

    @Test
    void findActiveByIp_onlyThatIp() {
        BlockedIp web01 = BlockedIp.of("203.0.113.9", "web-01", "ddos", BlockSource.MANUAL, null, T0, 0);
        BlockedIp web02 = BlockedIp.of("203.0.113.9", "web-02", "ddos", BlockSource.MANUAL, null, T0.plusSeconds(1), 0);
        repository.save(web01);
        repository.save(web02);
        repository.save(manual("203.0.113.10", T0, 0));
        flushAndClear();

        assertThat(repository.findActiveByIp("203.0.113.9", T0.plusSeconds(5))).containsExactly(web02, web01);
        assertThat(repository.findActiveByIp("192.0.2.1", T0)).isEmpty();
    }

    @Test
    void deleteById_unblocks() {
        BlockedIp block = manual("198.51.100.20", T0, 0);
        repository.save(block);
        flushAndClear();

        repository.deleteById(block.id());
        flushAndClear();

        assertThat(repository.findById(block.id())).isEmpty();
    }

    @Test
    void deleteExpired_removesOnlyExpiredBlocks() {
        BlockedIp permanent = manual("198.51.100.30", T0, 0);
        BlockedIp expired = manual("198.51.100.31", T0, 1);
        BlockedIp stillActive = manual("198.51.100.32", T0, 60);
        repository.save(permanent);
        repository.save(expired);
        repository.save(stillActive);
        flushAndClear();

        assertThat(repository.findExpired(T0.plusSeconds(120))).extracting(BlockedIp::id).containsExactly(expired.id());
        int deleted = repository.deleteExpired(T0.plusSeconds(120));

        assertThat(deleted).isEqualTo(1);
        assertThat(repository.findById(expired.id())).isEmpty();
        assertThat(repository.findById(permanent.id())).isPresent();
        assertThat(repository.findById(stillActive.id())).isPresent();
    }

    private static BlockedIp manual(String ip, Instant at, int ttlMinutes) {
        return BlockedIp.of(ip, null, "manual block", BlockSource.MANUAL, null, at, ttlMinutes);
    }
}
