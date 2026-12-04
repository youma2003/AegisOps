package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes the Markdown post-mortem of a closed incident from what commander stored: the incident, the decision and every
 * step with its status. A template for now; the LLM driver will write a richer one later (same table, same API).
 * Writing it again replaces the previous version (one post-mortem per incident).
 */
@Service
class PostmortemWriter {

    private final PostmortemCrudService postmortems;
    private final AiDecisionCrudService decisions;
    private final RemediationStepCrudService steps;
    private final Clock clock;

    @Autowired
    PostmortemWriter(PostmortemCrudService postmortems, AiDecisionCrudService decisions, RemediationStepCrudService steps) {
        this(postmortems, decisions, steps, Clock.systemUTC());
    }

    PostmortemWriter(PostmortemCrudService postmortems, AiDecisionCrudService decisions,
                     RemediationStepCrudService steps, Clock clock) {
        this.postmortems = postmortems;
        this.decisions = decisions;
        this.steps = steps;
        this.clock = clock;
    }

    Postmortem write(Incident incident, String summary) {
        Optional<AiDecision> decision = decisions.findByIncident(incident.id());
        List<RemediationStep> plan = steps.listByIncident(incident.id());
        StringBuilder md = new StringBuilder();
        md.append("# Post-mortem: ").append(incident.type()).append(" on ").append(incident.serverKey()).append("\n\n");
        md.append("- **Incident:** ").append(incident.id()).append('\n');
        md.append("- **Alert:** ").append(incident.anomalyId()).append(" · **Severity:** ").append(incident.severity()).append('\n');
        md.append("- **Outcome:** ").append(incident.status()).append('\n');
        md.append("- **Opened:** ").append(incident.openedAt());
        if (incident.resolvedAt() != null) {
            md.append(" · **Closed:** ").append(incident.resolvedAt())
                    .append(" · **Time to close:** ").append(Duration.between(incident.openedAt(), incident.resolvedAt()).toSeconds())
                    .append(" s");
        }
        md.append("\n\n## Diagnosis\n\n");
        decision.ifPresentOrElse(d -> md
                        .append("- **Runbook:** ").append(d.runbookId() == null ? "none" : d.runbookId()).append('\n')
                        .append("- **Root cause:** ").append(d.rootCause()).append('\n')
                        .append("- **Decided by:** ").append(d.model()).append(d.fallbackUsed() ? " (rule-based fallback)" : "")
                        .append(", confidence ").append(d.confidence()).append('\n'),
                () -> md.append("No decision recorded.\n"));
        md.append("\n## Remediation\n\n| # | Action | Target | Status | Attempts |\n|---|---|---|---|---|\n");
        plan.forEach(s -> md.append("| ").append(s.stepOrder()).append(" | ").append(s.action()).append(" | ")
                .append(s.target()).append(" | ").append(s.status()).append(" | ").append(s.attempts()).append(" |\n"));
        md.append("\n## Summary\n\n").append(summary).append("\n\n_Written by commander from the stored incident, decision and steps._\n");

        UUID id = postmortems.findByIncident(incident.id()).map(Postmortem::id).orElseGet(UUID::randomUUID);
        return postmortems.save(new Postmortem(id, incident.id(), md.toString(), clock.instant()));
    }
}
