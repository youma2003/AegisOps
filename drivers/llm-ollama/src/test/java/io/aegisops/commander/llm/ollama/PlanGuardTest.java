package io.aegisops.commander.llm.ollama;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlannedStep;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.aegisops.commander.infra.ActionType.BLOCK_IP;
import static io.aegisops.commander.infra.ActionType.ISOLATE;
import static io.aegisops.commander.infra.ActionType.REINTEGRATE;
import static io.aegisops.commander.infra.ActionType.RESTART;
import static io.aegisops.commander.infra.ActionType.STOP_CHAOS;
import static io.aegisops.commander.infra.ActionType.UNBLOCK_IP;
import static io.aegisops.commander.infra.ActionType.VERIFY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the LLM may propose, and what it may not. */
class PlanGuardTest {

    private static PlannedStep s(ActionType a, String target) {
        return new PlannedStep(a, target);
    }

    private static Plan plan(String code, PlannedStep... steps) {
        return new Plan(code, "cause", 0.9, List.of(steps), "llama3.2", false, "{}");
    }

    @Test
    void theRunbooksPlan_passes() {
        Plan ok = plan("RB-01", s(BLOCK_IP, "203.0.113.7"), s(BLOCK_IP, "198.51.100.23"), s(STOP_CHAOS, "web-01"), s(VERIFY, "web-01"));
        assertThat(PlanGuard.check(ok, Fixtures.ddos())).isSameAs(ok);
        Plan leak = plan("RB-02", s(ISOLATE, "api-01"), s(RESTART, "api-01"), s(VERIFY, "api-01"), s(REINTEGRATE, "api-01"));
        assertThat(PlanGuard.check(leak, Fixtures.memoryLeak())).isSameAs(leak);
    }

    @Test
    void anEscalation_passes() {
        Plan none = Plan.escalate("nothing fits", "llama3.2", false);
        assertThat(PlanGuard.check(none, Fixtures.ddos())).isSameAs(none);
    }

    @Test
    void anInventedRunbook_isRefused() {
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-99", s(VERIFY, "web-01")), Fixtures.ddos()))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("unknown runbook RB-99");
    }

    @Test
    void aRunbookForAnotherKindOfIncident_isRefused() {
        var latency = new io.aegisops.commander.llm.api.PlanRequest(io.aegisops.commander.infra.Incident.open("an-3",
                "api-01", io.aegisops.core.infra.AnomalyType.LATENCY_DEGRADATION, io.aegisops.core.infra.Severity.MEDIUM,
                Fixtures.NOW), List.of(), Fixtures.RUNBOOKS);
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-04", s(RESTART, "api-01"), s(VERIFY, "api-01")), latency))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("is for [SERVER_DOWN], not LATENCY_DEGRADATION");
    }

    @Test
    void blockingAnIpThatIsNotInTheAlert_isRefused() {
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-01", s(BLOCK_IP, "8.8.8.8"), s(VERIFY, "web-01")), Fixtures.ddos()))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("8.8.8.8");
    }

    @Test
    void touchingAnotherServer_isRefused() {
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-01", s(RESTART, "db-01"), s(VERIFY, "web-01")), Fixtures.ddos()))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("only web-01");
    }

    @Test
    void unblockingNoVerifyDuplicatesAndReintegrateWithoutIsolate_areRefused() {
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-01", s(UNBLOCK_IP, "203.0.113.7"), s(VERIFY, "web-01")), Fixtures.ddos()))
                .hasMessageContaining("UNBLOCK_IP");
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-01", s(BLOCK_IP, "203.0.113.7")), Fixtures.ddos()))
                .hasMessageContaining("VERIFY");
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-01", s(BLOCK_IP, "203.0.113.7"), s(BLOCK_IP, "203.0.113.7"),
                s(VERIFY, "web-01")), Fixtures.ddos())).hasMessageContaining("twice");
        assertThatThrownBy(() -> PlanGuard.check(plan("RB-02", s(REINTEGRATE, "api-01"), s(VERIFY, "api-01")), Fixtures.memoryLeak()))
                .hasMessageContaining("REINTEGRATE");
    }
}
