package io.aegisops.commander.llm.rules;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RuleBasedPlannerTest {

    private static final List<Runbook> ALL_RUNBOOKS = List.of(
            runbook("RB-01", "DDoS mitigation"), runbook("RB-02", "Memory leak"),
            runbook("RB-03", "CPU saturation"), runbook("RB-04", "Server down"));

    private final RuleBasedPlanner planner = new RuleBasedPlanner();

    @Test
    void ddos_blocksEachSuspectIp_thenStopsChaos_thenVerifies() {
        Plan plan = planner.plan(new PlanRequest(incident(AnomalyType.DDOS, "web-01"),
                List.of("203.0.113.7", "203.0.113.8", "203.0.113.9"), ALL_RUNBOOKS));

        assertThat(plan.runbookCode()).isEqualTo("RB-01");
        assertThat(plan.steps()).containsExactly(
                new PlannedStep(ActionType.BLOCK_IP, "203.0.113.7"),
                new PlannedStep(ActionType.BLOCK_IP, "203.0.113.8"),
                new PlannedStep(ActionType.BLOCK_IP, "203.0.113.9"),
                new PlannedStep(ActionType.STOP_CHAOS, "web-01"),
                new PlannedStep(ActionType.VERIFY, "web-01"));
        assertThat(plan.confidence()).isEqualTo(0.6);
        assertThat(plan.model()).isEqualTo("rules");
        assertThat(plan.fallbackUsed()).isTrue();
        assertThat(plan.rootCause()).contains("DDOS", "web-01", "3 suspect IP");
        assertThat(plan.rawJson()).startsWith("{\"runbook\":\"RB-01\"").contains("\"BLOCK_IP\"", "203.0.113.9");
    }

    @Test
    void memoryLeak_isolatesRestartsVerifiesReintegrates() {
        Plan plan = planner.plan(new PlanRequest(incident(AnomalyType.MEMORY_LEAK, "db-01"), List.of(), ALL_RUNBOOKS));

        assertThat(plan.runbookCode()).isEqualTo("RB-02");
        assertThat(plan.steps()).extracting(PlannedStep::action).containsExactly(
                ActionType.ISOLATE, ActionType.RESTART, ActionType.VERIFY, ActionType.REINTEGRATE);
        assertThat(plan.steps()).extracting(PlannedStep::target).containsOnly("db-01");
    }

    @Test
    void cpuSaturation_and_serverDown_followTheirRunbooks() {
        assertThat(planner.plan(new PlanRequest(incident(AnomalyType.CPU_SATURATION, "api-01"), List.of(), ALL_RUNBOOKS))
                .steps()).extracting(PlannedStep::action)
                .containsExactly(ActionType.ISOLATE, ActionType.STOP_CHAOS, ActionType.VERIFY, ActionType.REINTEGRATE);
        assertThat(planner.plan(new PlanRequest(incident(AnomalyType.SERVER_DOWN, "cache-01"), List.of(), ALL_RUNBOOKS))
                .steps()).extracting(PlannedStep::action)
                .containsExactly(ActionType.RESTART, ActionType.VERIFY);
    }

    @Test
    void noRunbookForTheType_escalates() {
        Plan plan = planner.plan(new PlanRequest(incident(AnomalyType.LATENCY_DEGRADATION, "web-02"), List.of(), ALL_RUNBOOKS));

        assertThat(plan.hasSteps()).isFalse();
        assertThat(plan.runbookCode()).isNull();
        assertThat(plan.rootCause()).contains("No runbook", "LATENCY_DEGRADATION");
    }

    @Test
    void runbookNotLoaded_escalates() {
        Plan plan = planner.plan(new PlanRequest(incident(AnomalyType.DDOS, "web-01"), List.of("203.0.113.7"), List.of()));

        assertThat(plan.hasSteps()).isFalse();
        assertThat(plan.rootCause()).contains("RB-01", "not loaded");
    }

    @Test
    void ddosWithoutSuspectIp_escalates() {
        Plan plan = planner.plan(new PlanRequest(incident(AnomalyType.DDOS, "web-01"), List.of(), ALL_RUNBOOKS));

        assertThat(plan.hasSteps()).isFalse();
        assertThat(plan.rootCause()).contains("without any suspect IP");
    }

    private static Incident incident(AnomalyType type, String server) {
        return Incident.open("an-" + type, server, type, Severity.CRITICAL, Instant.parse("2026-11-09T14:03:12Z"));
    }

    private static Runbook runbook(String code, String title) {
        return new Runbook(UUID.randomUUID(), code, title, "# " + title);
    }
}
