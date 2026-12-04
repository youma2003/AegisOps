package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.ProcessedRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JpaProcessedRequestRepository against PostgreSQL (table processed_request). */
class JpaProcessedRequestRepositoryTest extends PostgresJpaTest {

    @Autowired
    JpaProcessedRequestRepository repository;

    @Test
    void saveThenFindByKey_returnsSameRequest() {
        ProcessedRequest block = ProcessedRequest.of("key-1", "BLOCK_IP", UUID.randomUUID(), T0);
        ProcessedRequest unblock = ProcessedRequest.of("key-2", "UNBLOCK_IP", null, T0);

        repository.save(block);
        repository.save(unblock);
        flushAndClear();

        assertThat(repository.findByIdempotencyKey("key-1")).contains(block);
        assertThat(repository.findByIdempotencyKey("key-2")).contains(unblock);
        assertThat(repository.findByIdempotencyKey("never-seen")).isEmpty();
    }

    @Test
    void sameKeyTwice_isRejectedByTheDatabase() {
        repository.save(ProcessedRequest.of("key-dup", "BLOCK_IP", UUID.randomUUID(), T0));
        flushAndClear();

        assertThatThrownBy(() -> repository.save(ProcessedRequest.of("key-dup", "BLOCK_IP", UUID.randomUUID(), T0)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
