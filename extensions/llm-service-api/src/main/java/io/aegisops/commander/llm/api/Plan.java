package io.aegisops.commander.llm.api;

import io.aegisops.core.infra.Checks;

import java.util.List;

/**
 * What a planner proposes for an incident.
 *
 * @param runbookCode  e.g. {@code RB-01}; {@code null} when no runbook matches (the incident is escalated)
 * @param confidence   0..1; a CRITICAL incident below 0.7 waits for a human
 * @param model        e.g. {@code llama3.2}, or {@code rules} for the fallback
 * @param fallbackUsed true when the plan comes from the rule-based fallback, not from the LLM
 * @param rawJson      the planner's raw answer, kept for the post-mortem
 */
public record Plan(String runbookCode, String rootCause, double confidence, List<PlannedStep> steps,
                   String model, boolean fallbackUsed, String rawJson) {

    public Plan {
        Checks.notBlank(rootCause, "rootCause");
        Checks.inRange(confidence, 0, 1, "confidence");
        steps = Checks.listOf(steps, "steps");
        Checks.notBlank(model, "model");
        Checks.isTrue(runbookCode != null || steps.isEmpty(), "a plan without a runbook has no steps");
    }

    /** No runbook matches: nothing to run, a human must take over. */
    public static Plan escalate(String rootCause, String model, boolean fallbackUsed) {
        return new Plan(null, rootCause, 0.0, List.of(), model, fallbackUsed, null);
    }

    public boolean hasSteps() {
        return !steps.isEmpty();
    }
}
