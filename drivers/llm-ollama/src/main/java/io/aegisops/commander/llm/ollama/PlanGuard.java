package io.aegisops.commander.llm.ollama;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.llm.api.PlannedStep;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The guardrails between the LLM and the saga: the model only PROPOSES, and a proposal is used only if it passes
 * every rule below. Otherwise {@link InvalidPlanException}, and the incident is planned by the rules instead.
 * <ol>
 *   <li>the runbook is one of the runbooks commander gave it (no invented RB-99); no runbook means no steps;</li>
 *   <li>the runbook applies to this kind of incident: when its text says {@code anomaly type X}, X is the incident's type
 *       (found by the evaluation: the model once proposed "server down" for a latency problem);</li>
 *   <li>1 to {@value #MAX_STEPS} steps, each an action of {@link ActionType}, but never UNBLOCK_IP (only an undo does that);</li>
 *   <li>BLOCK_IP only on an IP named in the alert (the model cannot block anybody else);</li>
 *   <li>every other action only on the incident's own server;</li>
 *   <li>at least one VERIFY (a plan must check its result); no step twice; REINTEGRATE only after ISOLATE.</li>
 * </ol>
 */
final class PlanGuard {

    static final int MAX_STEPS = 12;
    private static final Pattern APPLIES_TO = Pattern.compile("anomaly type ([A-Z_]+)");

    private PlanGuard() {
    }

    static Plan check(Plan plan, PlanRequest request) {
        if (plan.runbookCode() == null) {
            return plan;                                          // escalation: nothing will run
        }
        Runbook runbook = request.runbooks().stream().filter(r -> r.code().equals(plan.runbookCode())).findFirst()
                .orElseThrow(() -> new InvalidPlanException("unknown runbook " + plan.runbookCode()));
        Set<String> appliesTo = new HashSet<>();
        Matcher m = APPLIES_TO.matcher(runbook.content());
        while (m.find()) {
            appliesTo.add(m.group(1));
        }
        String type = request.incident().type().name();
        if (!appliesTo.isEmpty() && !appliesTo.contains(type)) {
            throw new InvalidPlanException("runbook " + runbook.code() + " is for " + appliesTo + ", not " + type);
        }
        if (plan.steps().isEmpty() || plan.steps().size() > MAX_STEPS) {
            throw new InvalidPlanException("a plan needs 1 to " + MAX_STEPS + " steps, got " + plan.steps().size());
        }
        String server = request.incident().serverKey();
        Set<PlannedStep> seen = new HashSet<>();
        boolean isolated = false;
        boolean verifies = false;
        for (PlannedStep step : plan.steps()) {
            if (!seen.add(step)) {
                throw new InvalidPlanException("step " + step.action() + " " + step.target() + " appears twice");
            }
            switch (step.action()) {
                case UNBLOCK_IP -> throw new InvalidPlanException("UNBLOCK_IP is only used to undo a block");
                case BLOCK_IP -> {
                    if (!request.suspectIps().contains(step.target())) {
                        throw new InvalidPlanException("BLOCK_IP " + step.target() + ": not a suspect IP of the alert");
                    }
                }
                default -> {
                    if (!server.equals(step.target())) {
                        throw new InvalidPlanException(step.action() + " " + step.target() + ": only " + server + " may be touched");
                    }
                    if (step.action() == ActionType.ISOLATE) {
                        isolated = true;
                    } else if (step.action() == ActionType.REINTEGRATE && !isolated) {
                        throw new InvalidPlanException("REINTEGRATE without an ISOLATE before it");
                    } else if (step.action() == ActionType.VERIFY) {
                        verifies = true;
                    }
                }
            }
        }
        if (!verifies) {
            throw new InvalidPlanException("the plan never VERIFYs its result");
        }
        return plan;
    }
}
