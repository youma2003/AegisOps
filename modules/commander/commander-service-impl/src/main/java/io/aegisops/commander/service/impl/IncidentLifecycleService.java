package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.error.ConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Business service: the life of an incident outside the saga (opening it from an alert, the human decision).
 * Uses {@link IncidentCrudService}, never the repository. The saga (plan, steps, compensation) comes later.
 */
@Service
class IncidentLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(IncidentLifecycleService.class);

    private final IncidentCrudService incidents;
    private final Clock clock;

    @Autowired
    IncidentLifecycleService(IncidentCrudService incidents) {
        this(incidents, Clock.systemUTC());
    }

    /** For tests: a fixed clock makes the instants predictable. */
    IncidentLifecycleService(IncidentCrudService incidents, Clock clock) {
        this.incidents = incidents;
        this.clock = clock;
    }

    /**
     * Opens an incident in DETECTED for a critical alert. Idempotent: one anomaly gives at most one incident.
     *
     * <p>Not {@code @Transactional} on purpose: if two copies of the same alert race, the second insert is refused
     * by the UNIQUE constraint, which aborts its transaction; the stored incident is then read in a fresh one.
     */
    Incident open(AnomalyAlert alert) {
        Checks.notNull(alert, "alert");
        Optional<Incident> existing = incidents.findByAnomalyId(alert.anomalyId());
        if (existing.isPresent()) {
            log.info("Alert {} already has incident {}: nothing to open", alert.anomalyId(), existing.get().id());
            return existing.get();
        }
        Incident incident = Incident.open(alert.anomalyId(), alert.serverId(), alert.anomalyType(), alert.severity(),
                clock.instant());
        try {
            Incident saved = incidents.save(incident);
            log.info("Incident {} opened: {} {} on {}", saved.id(), saved.severity(), saved.type(), saved.serverKey());
            return saved;
        } catch (DataIntegrityViolationException race) {
            // Another copy of the same alert was stored between our read and our insert: return that one.
            return incidents.findByAnomalyId(alert.anomalyId()).orElseThrow(() -> race);
        }
    }

    /** The SRE approves the plan: AWAITING_APPROVAL → REMEDIATING. */
    @Transactional
    Incident approve(UUID incidentId, String actor) {
        return decide(incidentId, actor, IncidentStatus.REMEDIATING, "approved");
    }

    /** The SRE rejects the plan: AWAITING_APPROVAL → ESCALATED (the incident is closed). */
    @Transactional
    Incident reject(UUID incidentId, String actor) {
        return decide(incidentId, actor, IncidentStatus.ESCALATED, "rejected");
    }

    /**
     * Only an incident waiting for a human can be approved or rejected. This check is needed on top of the state
     * machine: PLANNED → REMEDIATING is also a legal transition, and "approve" must not skip the approval step.
     */
    private Incident decide(UUID incidentId, String actor, IncidentStatus target, String verb) {
        Checks.notBlank(actor, "actor");
        Incident incident = incidents.get(incidentId);
        if (incident.status() != IncidentStatus.AWAITING_APPROVAL) {
            throw new ConflictException(CommanderErrors.NOT_AWAITING_APPROVAL,
                    "Incident " + incidentId + " is " + incident.status() + ", not AWAITING_APPROVAL");
        }
        Incident saved = incidents.save(incident.moveTo(target, clock.instant()));
        log.info("Incident {} {} by {}: now {}", incidentId, verb, actor, saved.status());
        return saved;
    }
}
