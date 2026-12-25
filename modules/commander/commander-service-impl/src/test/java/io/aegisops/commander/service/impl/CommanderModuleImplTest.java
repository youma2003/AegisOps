package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.infra.RemediationOutcome;
import io.aegisops.commander.infra.DecidedBy;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.infra.event.RemediationCompletedPayload;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.commander.llm.api.PlannedStep;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.telemetry.infra.MetricSample;
import io.aegisops.telemetry.infra.ServerStatus;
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
        shield = null;                       // the saga is off unless a test wires shield and telemetry
        telemetry = null;
        commander = build(incidentRows);
    }

    /** Without a planner: incidents stay DETECTED (the planning tests below give one). */
    private CommanderModuleImpl build(InMemoryRepositories.Incidents incidentRepository) {
        return build(incidentRepository, null);
    }

    /** shield / telemetry seen by the saga: null = not wired (the saga is off), set by the saga tests. */
    FakeServices.FakeShield shield;
    FakeServices.FakeTelemetry telemetry;
    SagaRunner sagaRunner;
    /** What was published on aegis.remediation.completed. */
    final List<RemediationCompletedPayload> published = new java.util.ArrayList<>();
    /** Business metrics (Prometheus in the app). */
    final io.micrometer.core.instrument.simple.SimpleMeterRegistry meters = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();

    private CommanderModuleImpl build(InMemoryRepositories.Incidents incidentRepository, RemediationPlanner planner) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        IncidentCrudService incidents = new IncidentCrudService(incidentRepository);
        RemediationStepCrudService steps = new RemediationStepCrudService(stepRows);
        AiDecisionCrudService decisions = new AiDecisionCrudService(decisionRows);
        RunbookCrudService runbooks = new RunbookCrudService(runbookRows);
        PostmortemCrudService postmortems = new PostmortemCrudService(postmortemRows);
        PostmortemWriter writer = new PostmortemWriter(postmortems, decisions, steps, clock);
        StepActions actions = new StepActions(shield, telemetry);
        RemediationVerifier verifier = new RemediationVerifier(actions,
                new RemediationVerifier.Settings(3, 6, 0, 1000, 80, 70, 500), Pause.NONE);
        CompletionReporter reporter = new CompletionReporter(published::add, decisions, steps, meters);
        RemediationSaga saga = new RemediationSaga(incidents, steps, actions, verifier, writer, reporter, clock, 3, 0, Pause.NONE);
        sagaRunner = new SagaRunner(saga, incidents, new DirectExecutorService());
        return new CommanderModuleImpl(
                new IncidentLifecycleService(incidents, clock),
                new RemediationPlanningService(incidents, decisions, steps, runbooks, planner, clock),
                incidents, steps, decisions, postmortems, runbooks, sagaRunner, writer, reporter);
    }

    /** A planner like the rule-based one: DDoS → RB-01 → block each IP, then verify. */
    private static Plan ddosPlan(PlanRequest request, double confidence) {
        List<PlannedStep> planned = new java.util.ArrayList<>();
        request.suspectIps().forEach(ip -> planned.add(new PlannedStep(ActionType.BLOCK_IP, ip)));
        planned.add(new PlannedStep(ActionType.VERIFY, request.incident().serverKey()));
        return new Plan("RB-01", "DDoS from " + request.suspectIps().size() + " IPs", confidence, planned,
                "test-planner", false, "{}");
    }

    private static MetricSample metrics(int requestsPerSec) {
        return new MetricSample("web-01", NOW, 30, 40, 50, 0.0, requestsPerSec, ServerStatus.UP);
    }

    // ------------------------------------------------------------------ the saga (with fake shield and telemetry)

    @Nested
    class Saga {

        final FakeServices.Calls calls = new FakeServices.Calls();
        CommanderModuleImpl withSaga;

        @BeforeEach
        void wireShieldAndTelemetry() {
            shield = new FakeServices.FakeShield(calls);
            telemetry = new FakeServices.FakeTelemetry(calls);
            telemetry.metrics = server -> metrics(200);                  // healthy traffic after the blocks
            withSaga = build(incidentRows, request -> ddosPlan(request, 0.6));
        }

        @Test
        void approve_runsTheSaga_blocksEachIp_verifies_resolves_andWritesThePostmortem() {
            Incident waiting = withSaga.openIncident(alert("an-saga"));

            withSaga.approve(waiting.id(), "alice.sre");

            Incident resolved = withSaga.getIncident(waiting.id());
            assertThat(resolved.status()).isEqualTo(IncidentStatus.RESOLVED);
            assertThat(resolved.resolvedAt()).isEqualTo(NOW);
            assertThat(calls.log).containsExactly(
                    "BLOCK_IP 203.0.113.7 key=" + waiting.id() + "-1",
                    "BLOCK_IP 203.0.113.8 key=" + waiting.id() + "-2",
                    "METRICS web-01", "METRICS web-01", "METRICS web-01");
            assertThat(withSaga.listSteps(waiting.id())).extracting(RemediationStep::status)
                    .containsOnly(io.aegisops.commander.infra.StepStatus.DONE);
            assertThat(withSaga.getPostmortem(waiting.id()).markdown())
                    .contains("# Post-mortem: DDOS on web-01", "RESOLVED", "RB-01", "BLOCK_IP", "203.0.113.8", "resolved");
        }

        @Test
        void aPlanThatNeedsNoHuman_runsAtOnce() {
            CommanderModuleImpl sure = build(incidentRows, request -> ddosPlan(request, 0.9));

            Incident incident = sure.openIncident(alert("an-sure"));

            assertThat(sure.getIncident(incident.id()).status()).isEqualTo(IncidentStatus.RESOLVED);
        }

        @Test
        void aStepThatFails3Times_isCompensated_inReverseOrder() {
            shield.failingIps.add("203.0.113.8");
            Incident waiting = withSaga.openIncident(alert("an-fail"));

            withSaga.approve(waiting.id(), "alice.sre");

            assertThat(withSaga.getIncident(waiting.id()).status()).isEqualTo(IncidentStatus.COMPENSATED);
            assertThat(calls.log).containsExactly(
                    "BLOCK_IP 203.0.113.7 key=" + waiting.id() + "-1",
                    "BLOCK_IP 203.0.113.8 key=" + waiting.id() + "-2",
                    "BLOCK_IP 203.0.113.8 key=" + waiting.id() + "-2",      // same key: shield runs it once
                    "BLOCK_IP 203.0.113.8 key=" + waiting.id() + "-2",
                    "UNBLOCK_IP 203.0.113.7 key=" + waiting.id() + "-1-undo");
            List<RemediationStep> steps = withSaga.listSteps(waiting.id());
            assertThat(steps.get(0).status()).isEqualTo(io.aegisops.commander.infra.StepStatus.COMPENSATED);
            assertThat(steps.get(1).status()).isEqualTo(io.aegisops.commander.infra.StepStatus.FAILED);
            assertThat(steps.get(1).attempts()).isEqualTo(3);
            assertThat(steps.get(2).status()).isEqualTo(io.aegisops.commander.infra.StepStatus.PENDING);
            assertThat(withSaga.getPostmortem(waiting.id()).markdown()).contains("COMPENSATED", "failed after 3 attempts");
        }

        @Test
        void aFailedVerification_undoesEveryBlock_lastFirst() {
            telemetry.metrics = server -> metrics(5000);                 // the attack goes on
            Incident waiting = withSaga.openIncident(alert("an-verify"));

            withSaga.approve(waiting.id(), "alice.sre");

            assertThat(withSaga.getIncident(waiting.id()).status()).isEqualTo(IncidentStatus.COMPENSATED);
            assertThat(calls.log).filteredOn(c -> c.startsWith("METRICS")).hasSize(6);
            assertThat(calls.log).filteredOn(c -> c.startsWith("UNBLOCK")).containsExactly(
                    "UNBLOCK_IP 203.0.113.8 key=" + waiting.id() + "-2-undo",
                    "UNBLOCK_IP 203.0.113.7 key=" + waiting.id() + "-1-undo");
            assertThat(withSaga.getPostmortem(waiting.id()).markdown()).contains("Verification failed");
        }

        @Test
        void anUndoThatFailsToo_escalatesToAHuman() {
            telemetry.metrics = server -> metrics(5000);
            shield.failingUnblocks.add("203.0.113.7");
            Incident waiting = withSaga.openIncident(alert("an-undo"));

            withSaga.approve(waiting.id(), "alice.sre");

            Incident escalated = withSaga.getIncident(waiting.id());
            assertThat(escalated.status()).isEqualTo(IncidentStatus.ESCALATED);
            assertThat(escalated.isClosed()).isTrue();
            assertThat(withSaga.getPostmortem(waiting.id()).markdown()).contains("escalated to a human");
        }

        @Test
        void afterARestart_theSagaResumes_andSkipsTheDoneSteps() {
            Incident waiting = withSaga.openIncident(alert("an-resume"));
            Incident remediating = incidentRows.save(waiting.moveTo(IncidentStatus.REMEDIATING, NOW));
            RemediationStep first = stepRows.findByIncidentId(remediating.id()).get(0);
            stepRows.save(first.withAttempt().withStatus(io.aegisops.commander.infra.StepStatus.DONE));  // done before the crash

            sagaRunner.resumeInterruptedSagas();

            assertThat(withSaga.getIncident(remediating.id()).status()).isEqualTo(IncidentStatus.RESOLVED);
            assertThat(calls.log).filteredOn(c -> c.startsWith("BLOCK_IP"))
                    .containsExactly("BLOCK_IP 203.0.113.8 key=" + remediating.id() + "-2");
        }

        @Test
        void resolved_publishesTheOutcome_soShieldClosesTheAnomaly() {
            Incident waiting = withSaga.openIncident(alert("an-event"));
            assertThat(published).isEmpty();                              // nothing while it is still open

            withSaga.approve(waiting.id(), "alice.sre");

            assertThat(meters.get("aegis.incidents.opened").tag("type", "DDOS").counter().count()).isEqualTo(1);
            assertThat(meters.get("aegis.incidents.closed").tag("outcome", "RESOLVED").counter().count()).isEqualTo(1);
            assertThat(meters.get("aegis.incident.duration").tag("outcome", "RESOLVED").timer().count()).isEqualTo(1);

            assertThat(published).singleElement().satisfies(event -> {
                assertThat(event.incidentId()).isEqualTo(waiting.id().toString());
                assertThat(event.anomalyId()).isEqualTo("an-event");
                assertThat(event.serverId()).isEqualTo("web-01");
                assertThat(event.status()).isEqualTo(RemediationOutcome.RESOLVED);
                assertThat(event.runbookId()).isEqualTo("RB-01");
                assertThat(event.durationMs()).isZero();                  // fixed clock
                assertThat(event.actions()).extracting(RemediationCompletedPayload.Action::type,
                                RemediationCompletedPayload.Action::target, RemediationCompletedPayload.Action::result)
                        .containsExactly(
                                org.assertj.core.groups.Tuple.tuple(ActionType.BLOCK_IP, "203.0.113.7", "OK"),
                                org.assertj.core.groups.Tuple.tuple(ActionType.BLOCK_IP, "203.0.113.8", "OK"),
                                org.assertj.core.groups.Tuple.tuple(ActionType.VERIFY, "web-01", "OK"));
            });
        }

        @Test
        void compensated_publishesCompensated_withTheUndoneSteps() {
            shield.failingIps.add("203.0.113.8");
            Incident waiting = withSaga.openIncident(alert("an-undo-event"));

            withSaga.approve(waiting.id(), "alice.sre");

            assertThat(published).singleElement().satisfies(event -> {
                assertThat(event.status()).isEqualTo(RemediationOutcome.COMPENSATED);
                assertThat(event.actions()).extracting(RemediationCompletedPayload.Action::result)
                        .containsExactly("COMPENSATED", "FAILED");
            });
        }

        @Test
        void reject_executesNothing_andWritesWhy() {
            Incident waiting = withSaga.openIncident(alert("an-no"));

            withSaga.reject(waiting.id(), "alice.sre");

            assertThat(calls.log).isEmpty();
            assertThat(withSaga.getPostmortem(waiting.id()).markdown()).contains("ESCALATED", "rejected by alice.sre");
            assertThat(published).singleElement().satisfies(event -> {
                assertThat(event.status()).isEqualTo(RemediationOutcome.ESCALATED);
                assertThat(event.actions()).isEmpty();
            });
        }
    }

    // ------------------------------------------------------------------ planning (with a planner)

    @Nested
    class Planning {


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
            assertThat(withPlanner.getPostmortem(incident.id()).markdown()).contains("No runbook matches");
            assertThat(published).singleElement().satisfies(event -> {
                assertThat(event.status()).isEqualTo(RemediationOutcome.ESCALATED);
                assertThat(event.decidedBy()).isEqualTo(DecidedBy.FALLBACK);
            });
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
