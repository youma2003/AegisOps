package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.Checks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of the facade {@link CommanderModule}: the entry points (ws-rest, ws-kafka) only see the interface.
 * It delegates to the business service and to the CRUD services, and adds the checks the facade promises
 * (an unknown incident is a 404 for every method that takes an incident id).
 */
@Service
class CommanderModuleImpl implements CommanderModule {

    private static final Logger log = LoggerFactory.getLogger(CommanderModuleImpl.class);

    private final IncidentLifecycleService lifecycle;
    private final RemediationPlanningService planning;
    private final IncidentCrudService incidents;
    private final RemediationStepCrudService steps;
    private final AiDecisionCrudService decisions;
    private final PostmortemCrudService postmortems;
    private final RunbookCrudService runbooks;

    CommanderModuleImpl(IncidentLifecycleService lifecycle, RemediationPlanningService planning,
                        IncidentCrudService incidents, RemediationStepCrudService steps,
                        AiDecisionCrudService decisions, PostmortemCrudService postmortems,
                        RunbookCrudService runbooks) {
        this.lifecycle = lifecycle;
        this.planning = planning;
        this.incidents = incidents;
        this.steps = steps;
        this.decisions = decisions;
        this.postmortems = postmortems;
        this.runbooks = runbooks;
    }

    // ---- Incidents opened from alerts ----

    /**
     * Opens the incident (idempotent), then plans it once: a repeated alert returns the incident as it is.
     * If two instances plan the same incident at the same time, the loser returns the stored state.
     */
    @Override
    public Incident openIncident(AnomalyAlert alert) {
        Incident incident = lifecycle.open(alert);
        boolean toPlan = planning.enabled()
                && incident.status() == IncidentStatus.DETECTED
                && decisions.findByIncident(incident.id()).isEmpty();
        if (!toPlan) {
            return incident;
        }
        try {
            return planning.plan(incident, alert.suspectIps());
        } catch (DataIntegrityViolationException | ConcurrencyFailureException planningRace) {
            return incidents.get(incident.id());
        }
    }

    // ---- Incidents, read by the dashboard ----

    @Override
    public List<Incident> listIncidents() {
        return incidents.findAll();
    }

    @Override
    public List<Incident> listIncidents(IncidentStatus status) {
        return incidents.findByStatus(status);
    }

    @Override
    public Incident getIncident(UUID incidentId) {
        return incidents.get(incidentId);
    }

    @Override
    public List<RemediationStep> listSteps(UUID incidentId) {
        incidents.get(incidentId);                      // 404 for an unknown incident, not an empty list
        return steps.listByIncident(incidentId);
    }

    @Override
    public Optional<AiDecision> getDecision(UUID incidentId) {
        incidents.get(incidentId);                      // 404 for an unknown incident, not an empty Optional
        return decisions.findByIncident(incidentId);
    }

    // ---- Human in the loop ----

    @Override
    public Incident approve(UUID incidentId, String actor) {
        return lifecycle.approve(incidentId, actor);
    }

    @Override
    public Incident reject(UUID incidentId, String actor) {
        return lifecycle.reject(incidentId, actor);
    }

    // ---- Post-mortems ----

    @Override
    public Postmortem getPostmortem(UUID incidentId) {
        return postmortems.getByIncident(incidentId);
    }

    // ---- Runbooks ----

    @Override
    public List<Runbook> listRunbooks() {
        return runbooks.findAll();
    }

    @Override
    public Runbook getRunbook(String code) {
        return runbooks.get(code);
    }

    /** The Runbook record checks the code format (RB-01) and the blank fields: a 400 before anything is stored. */
    @Override
    public Runbook createRunbook(String code, String title, String content, String actor) {
        Checks.notBlank(actor, "actor");
        Runbook created = runbooks.create(new Runbook(UUID.randomUUID(), code, title, content));
        log.info("Runbook {} created by {}", created.code(), actor);
        return created;
    }
}
