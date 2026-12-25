package io.aegisops.commander.ws.rest;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.service.api.CommanderModule;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * /api/v1/incidents: read the incidents and take the human decision. Calls the facade only.
 *
 * <p>Until core-ws (JWT, roles VIEWER / SRE) is in place, the person who approves is given in the
 * {@code X-Actor} header (default {@code sre}); it is kept in the logs.
 */
@RestController
@RequestMapping("/api/v1/incidents")
@PreAuthorize("hasRole('VIEWER')")              // reading: VIEWER, SRE and ADMIN (role hierarchy of core-ws)
class IncidentController {

    /** An incident with its plan and the AI decision ({@code decision} is null before the diagnosis). */
    record IncidentDetails(Incident incident, List<RemediationStep> steps, AiDecision decision) {
    }

    private final CommanderModule commander;

    IncidentController(CommanderModule commander) {
        this.commander = commander;
    }

    /** GET /api/v1/incidents?status=AWAITING_APPROVAL : newest first. */
    @GetMapping
    List<Incident> list(@RequestParam(name = "status", required = false) IncidentStatus status) {
        return status == null ? commander.listIncidents() : commander.listIncidents(status);
    }

    /** GET /api/v1/incidents/{id} : the incident, its steps and the decision. */
    @GetMapping("/{id}")
    IncidentDetails get(@PathVariable("id") UUID id) {
        return new IncidentDetails(commander.getIncident(id), commander.listSteps(id),
                commander.getDecision(id).orElse(null));
    }

    /** POST /api/v1/incidents/{id}/approve : AWAITING_APPROVAL → REMEDIATING. SRE only; the actor is the token's user. */
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('SRE')")
    Incident approve(@PathVariable("id") UUID id, Authentication caller) {
        return commander.approve(id, caller.getName());
    }

    /** POST /api/v1/incidents/{id}/reject : AWAITING_APPROVAL → ESCALATED. SRE only. */
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('SRE')")
    Incident reject(@PathVariable("id") UUID id, Authentication caller) {
        return commander.reject(id, caller.getName());
    }
}
