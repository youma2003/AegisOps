package io.aegisops.commander.llm.ollama;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The LLM first, the rules when it cannot answer: errors, timeouts, the circuit breaker. */
class ResilientPlannerTest {

    private static final OllamaProperties SETTINGS = new OllamaProperties(true, "http://x", "llama3.2", "nomic-embed-text",
            768, Duration.ofMillis(300), 2, 50, 4, Duration.ofSeconds(30));

    private static final Plan LLM_PLAN = new Plan("RB-01", "LLM says DDoS", 0.9,
            List.of(new PlannedStep(ActionType.BLOCK_IP, "203.0.113.7"), new PlannedStep(ActionType.VERIFY, "web-01")),
            "llama3.2", false, "{\"llm\":true}");
    private static final Plan RULES_PLAN = new Plan("RB-01", "rule-based", 0.6,
            List.of(new PlannedStep(ActionType.VERIFY, "web-01")), "rules", true, "{\"runbook\":\"RB-01\"}");
    private static final RemediationPlanner RULES = request -> RULES_PLAN;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void theLlmAnswers_itsPlanIsUsed() {
        Plan plan = new ResilientPlanner(request -> LLM_PLAN, RULES, SETTINGS, meters).plan(Fixtures.ddos());
        assertThat(plan).isSameAs(LLM_PLAN);
        assertThat(meters.get("aegis.llm.plan").tag("source", "llm").timer().count()).isEqualTo(1);
    }

    @Test
    void theLlmFails_theRulesPlan_marked_withTheReason() {
        RemediationPlanner broken = request -> { throw new IllegalStateException("Connection refused: ollama"); };
        Plan plan = new ResilientPlanner(broken, RULES, SETTINGS, meters).plan(Fixtures.ddos());
        assertThat(plan.fallbackUsed()).isTrue();
        assertThat(plan.model()).isEqualTo("rules");
        assertThat(plan.steps()).isEqualTo(RULES_PLAN.steps());
        assertThat(plan.rawJson()).contains("\"fallbackReason\":\"error\"", "Connection refused", "\"rules\":{\"runbook\":\"RB-01\"}");
        assertThat(meters.get("aegis.llm.fallback").tag("reason", "error").counter().count()).isEqualTo(1);
    }

    @Test
    void anInvalidPlan_fallsBack_asInvalidPlan() {
        RemediationPlanner liar = request -> { throw new InvalidPlanException("BLOCK_IP 8.8.8.8: not a suspect IP"); };
        Plan plan = new ResilientPlanner(liar, RULES, SETTINGS, meters).plan(Fixtures.ddos());
        assertThat(plan.rawJson()).contains("invalid-plan", "8.8.8.8");
    }

    @Test
    void aSlowLlm_isCutAtTheTimeLimit() {
        RemediationPlanner slow = request -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return LLM_PLAN;
        };
        long start = System.nanoTime();
        Plan plan = new ResilientPlanner(slow, RULES, SETTINGS, meters).plan(Fixtures.ddos());
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000);
        assertThat(plan.rawJson()).contains("timeout");
    }

    @Test
    void afterRepeatedFailures_theCircuitOpens_andTheLlmIsNoLongerCalled() {
        AtomicInteger calls = new AtomicInteger();
        RemediationPlanner down = request -> {
            calls.incrementAndGet();
            throw new IllegalStateException("down");
        };
        ResilientPlanner planner = new ResilientPlanner(down, RULES, SETTINGS, meters);
        for (int i = 0; i < 4; i++) {
            planner.plan(Fixtures.ddos());                       // 4 failures out of 4 > 50 %
        }
        assertThat(planner.circuitState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(meters.get("aegis.llm.circuit.state").gauge().value()).isEqualTo(1);

        Plan plan = planner.plan(Fixtures.ddos());
        assertThat(calls).hasValue(4);                              // not called again while open
        assertThat(plan.rawJson()).contains("circuit-open");
    }
}
