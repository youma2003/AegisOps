package io.aegisops.commander.llm.rules;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.aegisops.core.infra.AnomalyType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Rule-based planner: anomaly type → runbook (RB-01..RB-04) → its steps, exactly as the runbooks describe them.
 * No LLM, always available: the fallback when the LLM is down.
 *
 * <p>Its confidence is fixed at {@value #CONFIDENCE}: a rule cannot read the context the way an LLM does, so a
 * CRITICAL incident planned by the rules always waits for a human (threshold 0.7).
 */
@Component
public class RuleBasedPlanner implements RemediationPlanner {

    public static final String MODEL = "rules";
    public static final double CONFIDENCE = 0.6;

    private static final Map<AnomalyType, String> RUNBOOK_BY_TYPE = Map.of(
            AnomalyType.DDOS, "RB-01",
            AnomalyType.MEMORY_LEAK, "RB-02",
            AnomalyType.CPU_SATURATION, "RB-03",
            AnomalyType.SERVER_DOWN, "RB-04");

    @Override
    public Plan plan(PlanRequest request) {
        Incident incident = request.incident();
        String code = RUNBOOK_BY_TYPE.get(incident.type());
        if (code == null) {
            return Plan.escalate("No runbook for " + incident.type() + " on " + incident.serverKey(), MODEL, true);
        }
        if (request.runbooks().stream().noneMatch(runbook -> runbook.code().equals(code))) {
            return Plan.escalate("Runbook " + code + " for " + incident.type() + " is not loaded", MODEL, true);
        }
        if (incident.type() == AnomalyType.DDOS && request.suspectIps().isEmpty()) {
            return Plan.escalate("DDoS on " + incident.serverKey() + " without any suspect IP to block", MODEL, true);
        }

        List<PlannedStep> steps = steps(incident, request.suspectIps());
        String rootCause = incident.type() + " on " + incident.serverKey()
                + (incident.type() == AnomalyType.DDOS ? " from " + request.suspectIps().size() + " suspect IP(s)" : "")
                + " (rule-based mapping to " + code + ")";
        return new Plan(code, rootCause, CONFIDENCE, steps, MODEL, true, rawJson(code, steps));
    }

    private static List<PlannedStep> steps(Incident incident, List<String> suspectIps) {
        String server = incident.serverKey();
        List<PlannedStep> steps = new ArrayList<>();
        switch (incident.type()) {
            case DDOS -> {
                suspectIps.forEach(ip -> steps.add(new PlannedStep(ActionType.BLOCK_IP, ip)));
                steps.add(new PlannedStep(ActionType.STOP_CHAOS, server));
                steps.add(new PlannedStep(ActionType.VERIFY, server));
            }
            case MEMORY_LEAK -> {
                steps.add(new PlannedStep(ActionType.ISOLATE, server));
                steps.add(new PlannedStep(ActionType.RESTART, server));
                steps.add(new PlannedStep(ActionType.VERIFY, server));
                steps.add(new PlannedStep(ActionType.REINTEGRATE, server));
            }
            case CPU_SATURATION -> {
                steps.add(new PlannedStep(ActionType.ISOLATE, server));
                steps.add(new PlannedStep(ActionType.STOP_CHAOS, server));
                steps.add(new PlannedStep(ActionType.VERIFY, server));
                steps.add(new PlannedStep(ActionType.REINTEGRATE, server));
            }
            case SERVER_DOWN -> {
                steps.add(new PlannedStep(ActionType.RESTART, server));
                steps.add(new PlannedStep(ActionType.VERIFY, server));
            }
            default -> {
                // no runbook: handled before
            }
        }
        return steps;
    }

    /** The plan as the LLM would return it, kept in ai_decision.raw_json (targets are IPs and server keys: no escaping needed). */
    private static String rawJson(String code, List<PlannedStep> steps) {
        return steps.stream()
                .map(step -> "{\"action\":\"" + step.action() + "\",\"target\":\"" + step.target() + "\"}")
                .collect(Collectors.joining(",", "{\"runbook\":\"" + code + "\",\"steps\":[", "]}"));
    }
}
