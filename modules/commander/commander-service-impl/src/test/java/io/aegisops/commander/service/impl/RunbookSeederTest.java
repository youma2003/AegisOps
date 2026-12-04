package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Runbook;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RunbookSeederTest {

    private final InMemoryRepositories.Runbooks rows = new InMemoryRepositories.Runbooks();
    private final RunbookCrudService runbooks = new RunbookCrudService(rows);
    private final RunbookSeeder seeder = new RunbookSeeder(runbooks);

    @Test
    void loadsTheFourBuiltInRunbooks_withTheirTitles() {
        assertThat(seeder.seed()).isEqualTo(4);

        assertThat(runbooks.findAll()).extracting(Runbook::code).containsExactly("RB-01", "RB-02", "RB-03", "RB-04");
        assertThat(runbooks.get("RB-01").title()).isEqualTo("DDoS mitigation");
        assertThat(runbooks.get("RB-01").content()).contains("BLOCK_IP", "UNBLOCK_IP", "VERIFY");
        assertThat(runbooks.get("RB-04").title()).isEqualTo("Server down");
    }

    @Test
    void secondStart_addsNothing_andKeepsEditedRunbooks() {
        seeder.seed();
        Runbook original = runbooks.get("RB-02");
        rows.save(new Runbook(original.id(), "RB-02", "Memory leak (edited)", "edited content"));

        assertThat(seeder.seed()).isZero();
        assertThat(runbooks.findAll()).hasSize(4);
        assertThat(runbooks.get("RB-02").title()).isEqualTo("Memory leak (edited)");
    }

    @Test
    void aRunbookAlreadyThere_isNotReplaced() {
        rows.save(new Runbook(UUID.randomUUID(), "RB-01", "Custom DDoS", "custom"));

        assertThat(seeder.seed()).isEqualTo(3);
        assertThat(runbooks.get("RB-01").title()).isEqualTo("Custom DDoS");
    }
}
