package io.aegisops.shield.dal.jpa;

import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.shield.infra.AuditEntry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JpaAuditEntryRepository against PostgreSQL (table audit_entry, append-only). */
class JpaAuditEntryRepositoryTest extends PostgresJpaTest {

    @Autowired
    JpaAuditEntryRepository repository;

    @Test
    void appendThenFindLatest_returnsSameEntry_withJsonDetails() {
        // Written in jsonb's own output form (keys by length, ", " and ": "), so the text comes back identical.
        AuditEntry entry = new AuditEntry(UUID.randomUUID(), "AI_COMMANDER", "BLOCK_IP", "203.0.113.7",
                "{\"ttl\": 60, \"server\": \"web-01\"}", "trace-1", T0);

        repository.append(entry);
        flushAndClear();

        assertThat(repository.findLatest(10)).containsExactly(entry);
    }

    @Test
    void findLatest_newestFirst_andLimited() {
        AuditEntry first = line("LOGIN", T0);
        AuditEntry second = line("RULE_UPDATED", T0.plusSeconds(1));
        AuditEntry third = line("BLOCK_IP", T0.plusSeconds(2));
        repository.append(first);
        repository.append(second);
        repository.append(third);
        flushAndClear();

        assertThat(repository.findLatest(2)).containsExactly(third, second);
        assertThat(repository.findLatest(10)).containsExactly(third, second, first);
    }

    @Test
    void sameIdTwice_isRefused_notOverwritten() {
        AuditEntry entry = line("LOGIN", T0);
        repository.append(entry);
        flushAndClear();

        AuditEntry forged = new AuditEntry(entry.id(), "mallory", "LOGIN", null, null, null, T0);
        assertThatThrownBy(() -> repository.append(forged)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseRefusesUpdate() {
        AuditEntry entry = line("LOGIN", T0);
        repository.append(entry);
        flushAndClear();

        assertThatThrownBy(() -> nativeUpdate("UPDATE audit_entry SET actor = 'mallory' WHERE id = :id", entry))
                .hasStackTraceContaining("append-only");
    }

    @Test
    void theDatabaseRefusesDelete() {
        AuditEntry entry = line("LOGIN", T0);
        repository.append(entry);
        flushAndClear();

        assertThatThrownBy(() -> nativeUpdate("DELETE FROM audit_entry WHERE id = :id", entry))
                .hasStackTraceContaining("append-only");
    }

    @Test
    void findLatest_needsAPositiveLimit() {
        assertThatThrownBy(() -> repository.findLatest(0)).isInstanceOf(ValidationException.class);
    }

    private void nativeUpdate(String sql, AuditEntry entry) {
        em.getEntityManager().createNativeQuery(sql).setParameter("id", entry.id()).executeUpdate();
    }

    @Test
    void search_filtersByActorAndAction_pagesNewestFirst() {
        AuditEntry a1 = new AuditEntry(UUID.randomUUID(), "alice", "BLOCK_IP", null, null, null, T0);
        AuditEntry a2 = new AuditEntry(UUID.randomUUID(), "alice", "LOGIN", null, null, null, T0.plusSeconds(1));
        AuditEntry a3 = new AuditEntry(UUID.randomUUID(), "alice", "BLOCK_IP", null, null, null, T0.plusSeconds(2));
        AuditEntry b1 = new AuditEntry(UUID.randomUUID(), "bob", "BLOCK_IP", null, null, null, T0.plusSeconds(3));
        for (AuditEntry e : new AuditEntry[]{a1, a2, a3, b1}) {
            repository.append(e);
        }
        flushAndClear();

        assertThat(repository.search("alice", null, PageQuery.first(10)).items()).containsExactly(a3, a2, a1);
        assertThat(repository.search(null, "BLOCK_IP", PageQuery.first(10)).items()).containsExactly(b1, a3, a1);
        assertThat(repository.search("alice", "BLOCK_IP", PageQuery.first(10)).items()).containsExactly(a3, a1);
        assertThat(repository.search(null, null, PageQuery.first(10)).totalItems()).isEqualTo(4);

        PageResult<AuditEntry> second = repository.search(null, null, new PageQuery(1, 3));
        assertThat(second.items()).containsExactly(a1);
        assertThat(second.totalItems()).isEqualTo(4);
        assertThat(second.getTotalPages()).isEqualTo(2);
        assertThat(repository.search("nobody", null, PageQuery.first(10)).items()).isEmpty();
    }

    private static AuditEntry line(String action, Instant at) {
        return new AuditEntry(UUID.randomUUID(), "alice", action, null, null, null, at);
    }
}
