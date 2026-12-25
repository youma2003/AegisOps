package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.StepStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The remediation saga: runs an incident's plan step by step through the other modules, and undoes what was done when
 * something fails. The steps touch other services, so there is no single database transaction to roll back:
 * every action has its compensation, run in reverse order.
 * <pre>
 * PLANNED → REMEDIATING → (each step: up to 3 attempts) → VERIFYING (VERIFY step) → RESOLVED
 *                     └── a step or the verification fails → COMPENSATING → COMPENSATED
 *                                                            (an undo fails too → FAILED → ESCALATED: a human takes over)
 * </pre>
 * Every status change is stored at once (remediation_step), so after a restart the saga resumes where it stopped:
 * DONE steps are skipped. Each call carries the step's idempotency key, so a step interrupted mid-call is not done twice.
 * A post-mortem is written whatever the outcome.
 */
@Service
class RemediationSaga {

    private static final Logger log = LoggerFactory.getLogger(RemediationSaga.class);

    private final IncidentCrudService incidents;
    private final RemediationStepCrudService steps;
    private final StepActions actions;
    private final RemediationVerifier verifier;
    private final PostmortemWriter postmortems;
    private final CompletionReporter reporter;
    private final Clock clock;
    private final int maxAttempts;
    private final long retryDelayMs;
    private final Pause pause;

    @Autowired
    RemediationSaga(IncidentCrudService incidents, RemediationStepCrudService steps, StepActions actions,
                    RemediationVerifier verifier, PostmortemWriter postmortems, CompletionReporter reporter,
                    @Value("${aegis.saga.max-attempts:3}") int maxAttempts,
                    @Value("${aegis.saga.retry-delay-ms:500}") long retryDelayMs) {
        this(incidents, steps, actions, verifier, postmortems, reporter, Clock.systemUTC(), maxAttempts, retryDelayMs,
                Pause.REAL);
    }

    RemediationSaga(IncidentCrudService incidents, RemediationStepCrudService steps, StepActions actions,
                    RemediationVerifier verifier, PostmortemWriter postmortems, CompletionReporter reporter, Clock clock,
                    int maxAttempts, long retryDelayMs, Pause pause) {
        this.incidents = incidents;
        this.steps = steps;
        this.actions = actions;
        this.verifier = verifier;
        this.postmortems = postmortems;
        this.reporter = reporter;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.retryDelayMs = retryDelayMs;
        this.pause = pause;
    }

    /** False while shield / telemetry are not reachable from this app (their gRPC clients are not wired yet). */
    boolean available() {
        return actions.available();
    }

    /** Runs (or resumes) the plan of an incident that is PLANNED, REMEDIATING or VERIFYING; any other one is left as is. */
    Incident run(UUID incidentId) {
        Incident incident = incidents.get(incidentId);
        if (incident.status() == IncidentStatus.PLANNED) {
            incident = move(incident, IncidentStatus.REMEDIATING);
        }
        if (incident.status() != IncidentStatus.REMEDIATING && incident.status() != IncidentStatus.VERIFYING) {
            log.info("Incident {} is {}: no saga to run", incidentId, incident.status());
            return incident;
        }
        log.info("Saga of incident {} starts ({} on {})", incidentId, incident.type(), incident.serverKey());

        List<RemediationStep> done = new ArrayList<>();
        for (RemediationStep step : steps.listByIncident(incidentId)) {
            if (step.status() == StepStatus.DONE) {
                done.add(step);                                  // resumed after a restart: already done
                continue;
            }
            if (step.status() == StepStatus.SKIPPED || step.status() == StepStatus.COMPENSATED) {
                continue;
            }
            if (step.action() == ActionType.VERIFY) {
                if (incident.status() == IncidentStatus.REMEDIATING) {
                    incident = move(incident, IncidentStatus.VERIFYING);
                }
                RemediationStep checking = steps.save(step.withStatus(StepStatus.RUNNING).withAttempt());
                if (!verifier.verify(incident, step.target())) {
                    steps.save(checking.withStatus(StepStatus.FAILED));
                    return compensate(incident, done, "Verification failed: " + step.target() + " is still unhealthy.");
                }
                done.add(steps.save(checking.withStatus(StepStatus.DONE)));
                continue;
            }
            Optional<RemediationStep> executed = execute(step, incident);
            if (executed.isEmpty()) {
                return compensate(incident, done, step.action() + " " + step.target() + " failed after "
                        + maxAttempts + " attempts.");
            }
            done.add(executed.get());
        }

        if (incident.status() == IncidentStatus.REMEDIATING) {
            incident = move(incident, IncidentStatus.VERIFYING);
        }
        Incident resolved = close(incident, IncidentStatus.RESOLVED,
                "All " + done.size() + " steps succeeded and the verification passed: the incident is resolved.");
        log.info("Saga of incident {}: RESOLVED", incidentId);
        return resolved;
    }

    /** Up to maxAttempts tries; every try is stored (RUNNING, attempts + 1) before the call. */
    private Optional<RemediationStep> execute(RemediationStep step, Incident incident) {
        RemediationStep current = step;
        while (current.attempts() < maxAttempts) {
            current = steps.save(current.withStatus(StepStatus.RUNNING).withAttempt());
            try {
                actions.run(current, incident);
                log.info("Incident {}: step {} {} {} done", incident.id(), current.stepOrder(), current.action(), current.target());
                return Optional.of(steps.save(current.withStatus(StepStatus.DONE)));
            } catch (RuntimeException failure) {
                log.warn("Incident {}: step {} {} {} failed (attempt {}/{}): {}", incident.id(), current.stepOrder(),
                        current.action(), current.target(), current.attempts(), maxAttempts, failure.getMessage());
                if (current.attempts() < maxAttempts) {
                    pause.sleep(retryDelayMs);
                }
            }
        }
        steps.save(current.withStatus(StepStatus.FAILED));
        return Optional.empty();
    }

    /** Undoes the done steps in reverse order. All undone → COMPENSATED; an undo fails → FAILED → ESCALATED. */
    private Incident compensate(Incident incident, List<RemediationStep> done, String cause) {
        log.warn("Incident {}: {} Compensating {} step(s)", incident.id(), cause, done.size());
        Incident compensating = move(incident, IncidentStatus.COMPENSATING);
        boolean allUndone = true;
        for (RemediationStep step : done.reversed()) {
            if (!step.needsCompensation()) {
                continue;                                        // RESTART, STOP_CHAOS, VERIFY cannot be undone
            }
            try {
                actions.compensate(step, compensating);
                steps.save(step.withStatus(StepStatus.COMPENSATED));
            } catch (RuntimeException failure) {
                allUndone = false;
                log.error("Incident {}: could not undo step {} {} {}: {}", incident.id(), step.stepOrder(),
                        step.compensationAction(), step.target(), failure.getMessage());
            }
        }
        Incident closed = allUndone
                ? close(compensating, IncidentStatus.COMPENSATED, cause
                        + " Every completed step was undone in reverse order: the system is back to its state before the remediation.")
                : close(move(compensating, IncidentStatus.FAILED), IncidentStatus.ESCALATED, cause
                        + " At least one undo failed too: the incident is escalated to a human.");
        log.warn("Saga of incident {}: {}", incident.id(), closed.status());
        return closed;
    }

    /**
     * Writes the post-mortem first, then stores the closed incident: whoever sees it closed also finds its report.
     * Then tells the other modules (aegis.remediation.completed): shield closes the anomaly of a RESOLVED incident.
     */
    private Incident close(Incident incident, IncidentStatus target, String summary) {
        Incident closed = incident.moveTo(target, clock.instant());
        postmortems.write(closed, summary);
        Incident saved = incidents.save(closed);
        reporter.report(saved);
        return saved;
    }

    private Incident move(Incident incident, IncidentStatus target) {
        return incidents.save(incident.moveTo(target, clock.instant()));
    }
}
