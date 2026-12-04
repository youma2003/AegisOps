package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.commander.llm.api.RemediationPlanner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Business service: the diagnosis of a new incident. Asks the planner (LLM extension) for a plan, stores the decision
 * and the steps, and moves the incident on:
 * <pre>
 * DETECTED → DIAGNOSING → PLANNED                      (the saga will run the steps)
 *                       → PLANNED → AWAITING_APPROVAL  (CRITICAL and confidence &lt; 0.7: a human decides)
 *                       → ESCALATED                    (no runbook matches)
 * </pre>
 * Executing the steps (the saga: BLOCK_IP through shield, ISOLATE through telemetry...) comes next.
 */
@Service
class RemediationPlanningService {

    private static final Logger log = LoggerFactory.getLogger(RemediationPlanningService.class);

    private final IncidentCrudService incidents;
    private final AiDecisionCrudService decisions;
    private final RemediationStepCrudService steps;
    private final RunbookCrudService runbooks;
    private final RemediationPlanner planner;
    private final Clock clock;

    /** The app provides the planner through a driver (llm-rules today); without one, incidents stay DETECTED. */
    @Autowired
    RemediationPlanningService(IncidentCrudService incidents, AiDecisionCrudService decisions,
                               RemediationStepCrudService steps, RunbookCrudService runbooks,
                               ObjectProvider<RemediationPlanner> planner) {
        this(incidents, decisions, steps, runbooks, planner.getIfAvailable(), Clock.systemUTC());
    }

    /** For tests: a given planner (or null) and a fixed clock. */
    RemediationPlanningService(IncidentCrudService incidents, AiDecisionCrudService decisions,
                               RemediationStepCrudService steps, RunbookCrudService runbooks,
                               RemediationPlanner planner, Clock clock) {
        this.incidents = incidents;
        this.decisions = decisions;
        this.steps = steps;
        this.runbooks = runbooks;
        this.planner = planner;
        this.clock = clock;
    }

    boolean enabled() {
        return planner != null;
    }

    /**
     * Plans a DETECTED incident. One transaction: the decision, the steps and the new status are stored together,
     * or not at all (if another instance planned the same incident first, its unique constraints refuse ours).
     */
    @Transactional
    Incident plan(Incident incident, List<String> suspectIps) {
        Instant now = clock.instant();
        Incident diagnosing = incidents.save(incident.moveTo(IncidentStatus.DIAGNOSING, now));

        long start = System.nanoTime();
        Plan plan = planner.plan(new PlanRequest(diagnosing, suspectIps, runbooks.findAll()));
        long latencyMs = (System.nanoTime() - start) / 1_000_000;

        AiDecision decision = decisions.save(new AiDecision(UUID.randomUUID(), diagnosing.id(), plan.model(),
                plan.runbookCode(), plan.rootCause(), plan.confidence(), latencyMs, plan.fallbackUsed(), plan.rawJson()));

        if (!plan.hasSteps()) {
            Incident escalated = incidents.save(diagnosing.moveTo(IncidentStatus.ESCALATED, now));
            log.warn("Incident {} escalated: {}", escalated.id(), plan.rootCause());
            return escalated;
        }

        List<PlannedStep> planned = plan.steps();
        for (int i = 0; i < planned.size(); i++) {
            steps.save(RemediationStep.planned(diagnosing.id(), i + 1, planned.get(i).action(), planned.get(i).target()));
        }

        Incident next = diagnosing.moveTo(IncidentStatus.PLANNED, now);
        if (decision.requiresApproval(next.severity())) {
            next = next.moveTo(IncidentStatus.AWAITING_APPROVAL, now);
        }
        Incident saved = incidents.save(next);
        log.info("Incident {} planned with {} ({} steps, confidence {}, by {}): {}", saved.id(), plan.runbookCode(),
                planned.size(), plan.confidence(), decision.decidedBy(), saved.status());
        return saved;
    }
}
