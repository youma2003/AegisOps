package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.RemediationEventPublisher;
import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.DecidedBy;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.RemediationOutcome;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.StepStatus;
import io.aegisops.commander.infra.event.RemediationCompletedPayload;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Tells the other modules that an incident ended: AutoRemediationCompletedEvent on aegis.remediation.completed.
 * Shield closes the anomaly of a RESOLVED incident; the others keep it open for a human.
 * <p>
 * Also counts incidents for Prometheus / Grafana: {@code aegis.incidents.opened} (tag type),
 * {@code aegis.incidents.closed} (tags type, outcome) and {@code aegis.incident.duration} (time to close: the MTTR).
 * <p>
 * Called after the closed incident is stored. A Kafka failure is logged, not thrown: the incident is closed either way,
 * and the post-mortem tells the story. Without a publisher (tests, an app without Kafka) nothing is sent.
 */
@Service
class CompletionReporter {

    private static final Logger log = LoggerFactory.getLogger(CompletionReporter.class);

    private final RemediationEventPublisher publisher;     // null: nothing to publish to
    private final AiDecisionCrudService decisions;
    private final RemediationStepCrudService steps;
    private final MeterRegistry meters;

    @Autowired
    CompletionReporter(ObjectProvider<RemediationEventPublisher> publisher, AiDecisionCrudService decisions,
                       RemediationStepCrudService steps, ObjectProvider<MeterRegistry> meters) {
        this(publisher.getIfAvailable(), decisions, steps, meters.getIfAvailable(SimpleMeterRegistry::new));
    }

    CompletionReporter(RemediationEventPublisher publisher, AiDecisionCrudService decisions,
                       RemediationStepCrudService steps) {
        this(publisher, decisions, steps, new SimpleMeterRegistry());
    }

    CompletionReporter(RemediationEventPublisher publisher, AiDecisionCrudService decisions,
                       RemediationStepCrudService steps, MeterRegistry meters) {
        this.publisher = publisher;
        this.decisions = decisions;
        this.steps = steps;
        this.meters = meters;
    }

    /** A new incident was opened from an alert (counted once, even if the alert comes again). */
    void opened(Incident incident) {
        Counter.builder("aegis.incidents.opened").tag("type", incident.type().name())
                .description("Incidents opened from critical alerts").register(meters).increment();
    }

    /** Publishes the outcome of a closed incident; does nothing for an incident that is not finished. */
    void report(Incident closed) {
        Optional<RemediationOutcome> outcome = closed.status().outcome();
        if (outcome.isEmpty()) {
            return;
        }
        count(closed, outcome.get());
        if (publisher == null) {
            return;
        }
        try {
            publisher.remediationCompleted(payload(closed, outcome.get()));
            log.info("Incident {}: AutoRemediationCompletedEvent published ({})", closed.id(), outcome.get());
        } catch (RuntimeException e) {
            log.error("Incident {}: AutoRemediationCompletedEvent not published: {}", closed.id(), e.getMessage(), e);
        }
    }

    private void count(Incident closed, RemediationOutcome outcome) {
        Counter.builder("aegis.incidents.closed").tag("type", closed.type().name()).tag("outcome", outcome.name())
                .description("Incidents closed, by outcome").register(meters).increment();
        if (closed.resolvedAt() != null) {
            Timer.builder("aegis.incident.duration").tag("type", closed.type().name()).tag("outcome", outcome.name())
                    .description("Time from the alert to the closed incident (MTTR)")
                    .publishPercentileHistogram().register(meters)
                    .record(Duration.between(closed.openedAt(), closed.resolvedAt()));
        }
    }

    RemediationCompletedPayload payload(Incident closed, RemediationOutcome outcome) {
        Optional<AiDecision> decision = decisions.findByIncident(closed.id());
        List<RemediationCompletedPayload.Action> actions = steps.listByIncident(closed.id()).stream()
                .filter(step -> step.status() == StepStatus.DONE || step.status() == StepStatus.COMPENSATED
                        || step.status() == StepStatus.FAILED)
                .map(step -> new RemediationCompletedPayload.Action(step.stepOrder(), step.action(), step.target(),
                        result(step), null))
                .toList();
        Long durationMs = closed.resolvedAt() == null ? null
                : Duration.between(closed.openedAt(), closed.resolvedAt()).toMillis();
        return new RemediationCompletedPayload(
                closed.id().toString(), closed.anomalyId(), closed.serverKey(), outcome,
                decision.map(AiDecision::rootCause).orElse(null),
                decision.map(AiDecision::runbookId).orElse(null),
                decision.filter(d -> !d.fallbackUsed()).map(d -> DecidedBy.LLM).orElse(DecidedBy.FALLBACK),
                actions, durationMs);
    }

    /** "OK" like the contract's example; otherwise what happened to the step. */
    private static String result(RemediationStep step) {
        return step.status() == StepStatus.DONE ? "OK" : step.status().name();
    }
}
