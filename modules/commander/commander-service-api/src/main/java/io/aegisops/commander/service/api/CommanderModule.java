package io.aegisops.commander.service.api;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.infra.event.AnomalyAlert;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Facade of the commander module (owner: M3): the ONLY way into it.
 *
 * <p>Called by commander-ws-kafka (critical alerts) and commander-ws-rest (dashboard, SRE approvals).
 * Implemented by CommanderModuleImpl in commander-service-impl.
 *
 * <p>Rules for every method:
 * <ul>
 *   <li>Unknown incident or runbook: {@link io.aegisops.core.infra.error.NotFoundException} (404).
 *       Invalid input: {@link io.aegisops.core.infra.error.ValidationException} (400).
 *       Not allowed in the current state: {@link io.aegisops.core.infra.error.ConflictException} (409).</li>
 *   <li>{@code actor} is the username taken from the JWT, kept for the audit trail.</li>
 * </ul>
 *
 * <p>Shared contract: only add methods, never rename or remove them.
 */
public interface CommanderModule {

    // ---- Incidents opened from alerts (commander-ws-kafka, topic aegis.alerts.critical) ----

    /**
     * Opens an incident for a critical alert, in status {@code DETECTED}, and starts the remediation.
     * Idempotent: one anomaly gives at most one incident, so the same alert twice returns the existing incident.
     */
    Incident openIncident(AnomalyAlert alert);

    // ---- Incidents, read by the dashboard (GET /api/v1/incidents) ----

    /** Every incident, newest first. */
    List<Incident> listIncidents();

    /** Incidents in the given status, newest first. */
    List<Incident> listIncidents(IncidentStatus status);

    /** One incident. */
    Incident getIncident(UUID incidentId);

    /** The remediation steps of an incident, ordered by step order. Empty while no plan exists yet. */
    List<RemediationStep> listSteps(UUID incidentId);

    /** What the AI (or the rule-based fallback) decided. Empty before the incident is diagnosed. */
    Optional<AiDecision> getDecision(UUID incidentId);

    // ---- Human in the loop (POST /api/v1/incidents/{id}/approve | /reject, role SRE) ----

    /** The SRE approves the plan: {@code AWAITING_APPROVAL → REMEDIATING}. 409 if not awaiting approval. */
    Incident approve(UUID incidentId, String actor);

    /** The SRE rejects the plan: {@code AWAITING_APPROVAL → ESCALATED}. 409 if not awaiting approval. */
    Incident reject(UUID incidentId, String actor);

    // ---- Post-mortems (GET /api/v1/postmortems/{incidentId}) ----

    /** The Markdown report written by the AI once the incident is closed. 404 if not written yet. */
    Postmortem getPostmortem(UUID incidentId);

    // ---- Runbooks: the repair procedures the AI follows (GET / POST /api/v1/runbooks) ----

    /** Every runbook, ordered by code. */
    List<Runbook> listRunbooks();

    /** One runbook by its code, e.g. {@code RB-01}. */
    Runbook getRunbook(String code);

    /** Adds a runbook and indexes it for the AI (vector store). 409 if the code is already used. */
    Runbook createRunbook(String code, String title, String content, String actor);
}
