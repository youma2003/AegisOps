package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.error.ValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The commander facade with its real services and in-memory repositories: business rules only, no database,
 * no Spring. The JPA side is tested in commander-dal-jpa.
 */
class CommanderModuleImplTest {

    private static final Instant NOW = Instant.parse("2026-11-09T14:03:12Z");

    InMemoryRepositories.Incidents incidentRows;
    InMemoryRepositories.Steps stepRows;
    InMemoryRepositories.Decisions decisionRows;
    InMemoryRepositories.Postmortems postmortemRows;
    InMemoryRepositories.Runbooks runbookRows;
    CommanderModuleImpl commander;

    @BeforeEach
    void setUp() {
        incidentRows = new InMemoryRepositories.Incidents();
        stepRows = new InMemoryRepositories.Steps();
        decisionRows = new InMemoryRepositories.Decisions();
        postmortemRows = new InMemoryRepositories.Postmortems();
        runbookRows = new InMemoryRepositories.Runbooks();
        commander = build(incidentRows);
    }

    /** Without a planner: incidents stay DETECTED (the planning tests below give one). */
    private CommanderModuleImpl build(InMemoryRepositories.Incidents incidentRepository) {
        return build(incidentRepository, null);
    }

    private CommanderModuleImpl build(InMemoryRepositories.Incidents incidentRepository, RemediationPlanner planner) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        IncidentCrudService incidents = new IncidentCrudService(incidentRepository);
        RemediationStepCrudService steps = new RemediationStepCrudService(stepRows);
        AiDecisionCrudService decisions = new AiDecisionCrudService(decisionRows);
        RunbookCrudService runbooks = new RunbookCrudService(runbookRows);
        return new CommanderModuleImpl(
                new IncidentLifecycleService(incidents, clock),
                new RemediationPlanningService(incidents, decisions, steps, runbooks, planner, clock),
                incidents, steps, decisions,
                new PostmortemCrudService(postmortemRows),
                runbooks);
    }

    // ------------------------------------------------------------------ planning (with a planner)

    @Nested
    class Planning {

        /** A planner like the rule-based one: DDoS → RB-01 → block each IP, then verify. */
        private Plan ddosPlan(PlanRequest request, double confidence) {
            List<PlannedStep> planned = new java.util.ArrayList<>();
            request.suspectIps().forEach(ip -> planned.add(new PlannedStep(ActionType.BLOCK_IP, ip)));
            planned.add(new PlannedStep(ActionType.VERIFY, request.incident().serverKey()));
            return new Plan("RB-01", "DDoS from " + request.suspectIps().size() + " IPs", confidence, planned,
                    "test-planner", false, "{}");
        }

        @Test
        void criticalAndLowConfidence_waitsForAHuman_withDecisionAndOrderedSteps() {
            CommanderModuleImpl withPlanner = build(incidentRows, request -> ddosPlan(request, 0.6));

            Incident incident = withPlanner.openIncident(alert("an-plan"));

            assertThat(incident.status()).isEqualTo(IncidentStatus.AWAITING_APPROVAL);
            assertThat(withPlanner.getDecision(incident.id())).get()
                    .satisfies(d -> {
                        assertThat(d.runbookId()).isEqualTo("RB-01");
                        assertThat(d.confidence()).isEqualTo(0.6);
                        assertThat(d.model()).isEqualTo("test-planner");
                    });
            assertThat(withPlanner.listSteps(incident.id()))
                    .extracting(RemediationStep::stepOrder, RemediationStep::action, RemediationStep::target)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(1, ActionType.BLOCK_IP, "203.0.113.7"),
                            org.assertj.core.groups.Tuple.tuple(2, ActionType.BLOCK_IP, "203.0.113.8"),
                            org.assertj.core.groups.Tuple.tuple(3, ActionType.VERIFY, "web-01"));
        }

        @Test
        void highConfidence_isPlanned_withoutAskingAHuman() {
            Incident incident = build(incidentRows, request -> ddosPlan(request, 0.9)).openIncident(alert("an-sure"));

            assertThat(incident.status()).isEqualTo(IncidentStatus.PLANNED);
        }

        @Test
        void noRunbook_escalates_andKeepsTheDecision() {
            CommanderModuleImpl withPlanner = build(incidentRows,
                    request -> Plan.escalate("No runbook for DDOS", "test-planner", true));

            Incident incident = withPlanner.openIncident(alert("an-none"));

            assertThat(incident.status()).isEqualTo(IncidentStatus.ESCALATED);
            assertThat(incident.isClosed()).isTrue();
            assertThat(withPlanner.listSteps(incident.id())).isEmpty();
            assertThat(withPlanner.getDecision(incident.id())).get()
                    .satisfies(d -> assertThat(d.runbookId()).isNull());
        }

        @Test
        void theSameAlertTwice_isPlannedOnce() {
            int[] calls = {0};
            CommanderModuleImpl withPlanner = build(incidentRows, request -> {
                calls[0]++;
                return ddosPlan(request, 0.6);
            });

            Incident first = withPlanner.openIncident(alert("an-twice"));
            Incident second = withPlanner.openIncident(alert("an-twice"));

            assertThat(second).isEqualTo(first);
            assertThat(calls[0]).isEqualTo(1);
            assertThat(stepRows.rows).hasSize(3);
            assertThat(decisionRows.rows).hasSize(1);
        }

        @Test
        void theWholeHumanLoop_alert_plan_approve() {
            CommanderModuleImpl withPlanner = build(incidentRows, request -> ddosPlan(request, 0.6));
            Incident waiting = withPlanner.openIncident(alert("an-loop"));

            Incident approved = withPlanner.approve(waiting.id(), "alice.sre");

            assertThat(approved.status()).isEqualTo(IncidentStatus.REMEDIATING);
        }
    }

    // ------------------------------------------------------------------ openIncident

    @Nested
    class OpenIncident {

        @Test
        void aCriticalAlert_opensADetectedIncident() {
            Incident incident = commander.openIncident(alert("an-5521"));

            assertThat(incident.status()).isEqualTo(IncidentStatus.DETECTED);
            assertThat(incident.anomalyId()).isEqualTo("an-5521");
            assertThat(incident.serverKey()).isEqualTo("web-01");
            assertThat(incident.type()).isEqualTo(AnomalyType.DDOS);
            assertThat(incident.severity()).isEqualTo(Severity.CRITICAL);
            assertThat(incident.openedAt()).isEqualTo(NOW);
            assertThat(incidentRows.rows).containsValue(incident);
        }

        @Test
        void theSameAlertTwice_givesTheSameIncident() {
            Incident first = commander.openIncident(alert("an-dup"));
            Incident second = commander.openIncident(alert("an-dup"));

            assertThat(second).isEqualTo(first);
            assertThat(incidentRows.rows).hasSize(1);
        }

        @Test
        void twoCopiesRacing_theLoserReturnsTheStoredIncident() {
            // The first read sees nothing (the other copy is not stored yet); when we insert, it is there.
            Incident storedByTheOtherCopy = Incident.open("an-race", "web-01", AnomalyType.DDOS, Severity.CRITICAL, NOW);
            InMemoryRepositories.Incidents racing = new InMemoryRepositories.Incidents() {
                boolean firstRead = true;

                @Override
                public Optional<Incident> findByAnomalyId(String anomalyId) {
                    if (firstRead) {
                        firstRead = false;
                        rows.put(storedByTheOtherCopy.id(), storedByTheOtherCopy);
                        return Optional.empty();
                    }
                    return super.findByAnomalyId(anomalyId);
                }
            };

            Incident result = build(racing).openIncident(alert("an-race"));

            assertThat(result).isEqualTo(storedByTheOtherCopy);
            assertThat(racing.rows).hasSize(1);
        }

        @Test
        void noAlert_is400() {
            assertThatThrownBy(() -> commander.openIncident(null)).isInstanceOf(ValidationException.class);
        }
    }

    // ------------------------------------------------------------------ reading incidents

    @Nested
    class ReadingIncidents {

        @Test
        void getIncident_unknown_is404() {
            assertThatThrownBy(() -> commander.getIncident(UUID.randomUUID())).isInstanceOf(NotFoundException.class);
        }

        @Test
        void listIncidents_all_and_byStatus() {
            Incident detected = commander.openIncident(alert("an-a"));
            Incident waiting = storedAwaitingApproval("an-b");

            assertThat(commander.listIncidents()).containsExactlyInAnyOrder(detected, waiting);
            assertThat(commander.listIncidents(IncidentStatus.AWAITING_APPROVAL)).containsExactly(waiting);
            assertThat(commander.listIncidents(IncidentStatus.RESOLVED)).isEmpty();
        }

        @Test
        void listIncidents_withoutStatus_is400() {
            assertThatThrownBy(() -> commander.listIncidents(null)).isInstanceOf(ValidationException.class);
        }

        @Test
        void listSteps_returnsThePlanInOrder() {
            Incident incident = commander.openIncident(alert("an-steps"));
            RemediationStep verify = stepRows.save(RemediationStep.planned(incident.id(), 2, ActionType.VERIFY, "web-01"));
            RemediationStep block = stepRows.save(RemediationStep.planned(incident.id(), 1, ActionType.BLOCK_IP, "203.0.113.7"));

            assertThat(commander.listSteps(incident.id())).containsExactly(block, verify);
        }

        @Test
        void listSteps_noPlanYet_isEmpty_butUnknownIncident_is404() {
            Incident incident = commander.openIncident(alert("an-no-plan"));

            assertThat(commander.listSteps(incident.id())).isEmpty();
            assertThatThrownBy(() -> commander.listSteps(UUID.randomUUID())).isInstanceOf(NotFoundException.class);
        }

        @Test
        void getDecision_emptyBeforeDiagnosis_thenTheDecision() {
            Incident incident = commander.openIncident(alert("an-decision"));
            assertThat(commander.getDecision(incident.id())).isEmpty();

            AiDecision decision = decisionRows.save(new AiDecision(UUID.randomUUID(), incident.id(), "llama3.2", "RB-01",
                    "DDoS from 3 IPs", 0.9, 1800, false, "{}"));

            assertThat(commander.getDecision(incident.id())).contains(decision);
            assertThatThrownBy(() -> commander.getDecision(UUID.randomUUID())).isInstanceOf(NotFoundException.class);
        }
    }

    // ------------------------------------------------------------------ human in the loop

    @Nested
    class HumanInTheLoop {

        @Test
        void approve_movesAWaitingIncidentToRemediating() {
            Incident waiting = storedAwaitingApproval("an-approve");

            Incident approved = commander.approve(waiting.id(), "alice.sre");

            assertThat(approved.status()).isEqualTo(IncidentStatus.REMEDIATING);
            assertThat(commander.getIncident(waiting.id()).status()).isEqualTo(IncidentStatus.REMEDIATING);
        }

        @Test
        void reject_escalatesAndClosesTheIncident() {
            Incident waiting = storedAwaitingApproval("an-reject");

            Incident rejected = commander.reject(waiting.id(), "alice.sre");

            assertThat(rejected.status()).isEqualTo(IncidentStatus.ESCALATED);
            assertThat(rejected.isClosed()).isTrue();
            assertThat(rejected.resolvedAt()).isEqualTo(NOW);
        }

        @Test
        void approve_aPlannedIncident_is409_evenThoughPlannedToRemediatingIsLegal() {
            Incident planned = incidentRows.save(Incident.open("an-planned", "web-01", AnomalyType.DDOS, Severity.HIGH, NOW)
                    .moveTo(IncidentStatus.DIAGNOSING, NOW)
                    .moveTo(IncidentStatus.PLANNED, NOW));

            assertThatThrownBy(() -> commander.approve(planned.id(), "alice.sre"))
                    .isInstanceOf(ConflictException.class)
                    .extracting(e -> ((AegisException) e).type().slug())
                    .isEqualTo("incident-not-awaiting-approval");
            assertThat(commander.getIncident(planned.id()).status()).isEqualTo(IncidentStatus.PLANNED);
        }

        @Test
        void reject_aDetectedIncident_is409() {
            Incident detected = commander.openIncident(alert("an-detected"));

            assertThatThrownBy(() -> commander.reject(detected.id(), "alice.sre")).isInstanceOf(ConflictException.class);
        }

        @Test
        void approve_unknownIncident_is404_and_blankActor_is400() {
            Incident waiting = storedAwaitingApproval("an-actor");

            assertThatThrownBy(() -> commander.approve(UUID.randomUUID(), "alice.sre")).isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> commander.approve(waiting.id(), " ")).isInstanceOf(ValidationException.class);
            assertThat(commander.getIncident(waiting.id()).status()).isEqualTo(IncidentStatus.AWAITING_APPROVAL);
        }
    }

    // ------------------------------------------------------------------ post-mortems

    @Test
    void getPostmortem_missing_is404_thenTheReport() {
        Incident incident = commander.openIncident(alert("an-pm"));
        assertThatThrownBy(() -> commander.getPostmortem(incident.id())).isInstanceOf(NotFoundException.class);

        Postmortem report = postmortemRows.save(new Postmortem(UUID.randomUUID(), incident.id(), "# DDoS on web-01", NOW));

        assertThat(commander.getPostmortem(incident.id())).isEqualTo(report);
    }

    // ------------------------------------------------------------------ runbooks

    @Nested
    class Runbooks {

        @Test
        void createRunbook_thenGetAndList() {
            Runbook created = commander.createRunbook("RB-01", "DDoS mitigation", "1. BLOCK_IP  2. VERIFY", "admin");

            assertThat(commander.getRunbook("RB-01")).isEqualTo(created);
            assertThat(commander.listRunbooks()).containsExactly(created);
        }

        @Test
        void listRunbooks_isOrderedByCode() {
            Runbook rb2 = commander.createRunbook("RB-02", "Memory leak", "1. ISOLATE", "admin");
            Runbook rb1 = commander.createRunbook("RB-01", "DDoS mitigation", "1. BLOCK_IP", "admin");

            assertThat(commander.listRunbooks()).containsExactly(rb1, rb2);
        }

        @Test
        void createRunbook_codeAlreadyUsed_is409() {
            commander.createRunbook("RB-01", "DDoS mitigation", "1. BLOCK_IP", "admin");

            assertThatThrownBy(() -> commander.createRunbook("RB-01", "Again", "...", "admin"))
                    .isInstanceOf(ConflictException.class)
                    .extracting(e -> ((AegisException) e).type().slug())
                    .isEqualTo("runbook-code-taken");
        }

        @Test
        void createRunbook_raceOnTheSameCode_is409() {
            // existsByCode says "free", then the insert hits the UNIQUE constraint.
            InMemoryRepositories.Runbooks racing = new InMemoryRepositories.Runbooks() {
                @Override
                public boolean existsByCode(String code) {
                    return false;
                }
            };
            racing.save(new Runbook(UUID.randomUUID(), "RB-07", "First", "..."));
            RunbookCrudService service = new RunbookCrudService(racing);

            assertThatThrownBy(() -> service.create(new Runbook(UUID.randomUUID(), "RB-07", "Second", "...")))
                    .isInstanceOf(ConflictException.class);
        }

        @Test
        void createRunbook_badInput_is400() {
            assertThatThrownBy(() -> commander.createRunbook("DDOS", "t", "c", "admin")).isInstanceOf(ValidationException.class);
            assertThatThrownBy(() -> commander.createRunbook("RB-01", " ", "c", "admin")).isInstanceOf(ValidationException.class);
            assertThatThrownBy(() -> commander.createRunbook("RB-01", "t", "c", "")).isInstanceOf(ValidationException.class);
            assertThat(commander.listRunbooks()).isEmpty();
        }

        @Test
        void getRunbook_unknown_is404() {
            assertThatThrownBy(() -> commander.getRunbook("RB-99")).isInstanceOf(NotFoundException.class);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static AnomalyAlert alert(String anomalyId) {
        return new AnomalyAlert(anomalyId, "web-01", AnomalyType.DDOS, Severity.CRITICAL, NOW,
                "rps_per_ip", 812, 500, List.of("203.0.113.7", "203.0.113.8"));
    }

    /** An incident the AI could not decide alone: CRITICAL and low confidence → waiting for a human. */
    private Incident storedAwaitingApproval(String anomalyId) {
        return incidentRows.save(Incident.open(anomalyId, "web-01", AnomalyType.DDOS, Severity.CRITICAL, NOW)
                .moveTo(IncidentStatus.DIAGNOSING, NOW)
                .moveTo(IncidentStatus.PLANNED, NOW)
                .moveTo(IncidentStatus.AWAITING_APPROVAL, NOW));
    }
}
