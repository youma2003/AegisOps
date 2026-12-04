package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.AiDecisionRepository;
import io.aegisops.commander.dal.IncidentRepository;
import io.aegisops.commander.dal.PostmortemRepository;
import io.aegisops.commander.dal.RemediationStepRepository;
import io.aegisops.commander.dal.RunbookRepository;
import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory fakes of the commander-dal-api contracts: the business logic is tested without a database.
 * They mimic what matters from PostgreSQL: the sort orders and the UNIQUE constraints (same exception as Spring).
 */
final class InMemoryRepositories {

    private InMemoryRepositories() {
    }

    static class Incidents implements IncidentRepository {
        final Map<UUID, Incident> rows = new LinkedHashMap<>();

        @Override
        public List<Incident> findAll() {
            return rows.values().stream().sorted(Comparator.comparing(Incident::openedAt).reversed()).toList();
        }

        @Override
        public List<Incident> findByStatus(IncidentStatus status) {
            return findAll().stream().filter(i -> i.status() == status).toList();
        }

        @Override
        public Optional<Incident> findById(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override
        public Optional<Incident> findByAnomalyId(String anomalyId) {
            return rows.values().stream().filter(i -> i.anomalyId().equals(anomalyId)).findFirst();
        }

        @Override
        public Incident save(Incident incident) {
            boolean taken = rows.values().stream()
                    .anyMatch(i -> i.anomalyId().equals(incident.anomalyId()) && !i.id().equals(incident.id()));
            if (taken) {
                throw new DataIntegrityViolationException("uk_incident_anomaly_id");   // like the UNIQUE constraint
            }
            rows.put(incident.id(), incident);
            return incident;
        }
    }

    static class Steps implements RemediationStepRepository {
        final Map<UUID, RemediationStep> rows = new LinkedHashMap<>();

        @Override
        public List<RemediationStep> findByIncidentId(UUID incidentId) {
            return rows.values().stream().filter(s -> s.incidentId().equals(incidentId))
                    .sorted(Comparator.comparingInt(RemediationStep::stepOrder)).toList();
        }

        @Override
        public Optional<RemediationStep> findByIdempotencyKey(String key) {
            return rows.values().stream().filter(s -> s.idempotencyKey().equals(key)).findFirst();
        }

        @Override
        public RemediationStep save(RemediationStep step) {
            rows.put(step.id(), step);
            return step;
        }
    }

    static class Decisions implements AiDecisionRepository {
        final Map<UUID, AiDecision> rows = new LinkedHashMap<>();

        @Override
        public Optional<AiDecision> findByIncidentId(UUID incidentId) {
            return rows.values().stream().filter(d -> d.incidentId().equals(incidentId)).findFirst();
        }

        @Override
        public AiDecision save(AiDecision decision) {
            rows.put(decision.id(), decision);
            return decision;
        }
    }

    static class Postmortems implements PostmortemRepository {
        final Map<UUID, Postmortem> rows = new LinkedHashMap<>();

        @Override
        public Optional<Postmortem> findByIncidentId(UUID incidentId) {
            return rows.values().stream().filter(p -> p.incidentId().equals(incidentId)).findFirst();
        }

        @Override
        public Postmortem save(Postmortem postmortem) {
            rows.put(postmortem.id(), postmortem);
            return postmortem;
        }
    }

    static class Runbooks implements RunbookRepository {
        final Map<UUID, Runbook> rows = new LinkedHashMap<>();

        @Override
        public List<Runbook> findAll() {
            return rows.values().stream().sorted(Comparator.comparing(Runbook::code)).toList();
        }

        @Override
        public Optional<Runbook> findByCode(String code) {
            return rows.values().stream().filter(r -> r.code().equals(code)).findFirst();
        }

        @Override
        public boolean existsByCode(String code) {
            return findByCode(code).isPresent();
        }

        @Override
        public Runbook save(Runbook runbook) {
            boolean taken = rows.values().stream()
                    .anyMatch(r -> r.code().equals(runbook.code()) && !r.id().equals(runbook.id()));
            if (taken) {
                throw new DataIntegrityViolationException("uk_runbook_code");   // like the UNIQUE constraint
            }
            rows.put(runbook.id(), runbook);
            return runbook;
        }
    }
}
