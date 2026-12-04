package io.aegisops.commander.ws.rest;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.Postmortem;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP layer alone: real controllers and error handler, and a small fake facade. Checks the URLs, the JSON,
 * the status codes and the problem+json errors. The business rules are tested in commander-service-impl.
 */
class CommanderApiTest {

    private static final Instant NOW = Instant.parse("2026-11-09T14:03:12Z");

    private FakeCommander commander;
    private MockMvc mvc;
    private Incident waiting;

    @BeforeEach
    void setUp() {
        commander = new FakeCommander();
        waiting = Incident.open("an-5521", "web-01", AnomalyType.DDOS, Severity.CRITICAL, NOW)
                .moveTo(IncidentStatus.DIAGNOSING, NOW).moveTo(IncidentStatus.PLANNED, NOW)
                .moveTo(IncidentStatus.AWAITING_APPROVAL, NOW);
        commander.incidents.add(waiting);
        commander.steps.add(RemediationStep.planned(waiting.id(), 1, ActionType.BLOCK_IP, "203.0.113.7"));
        commander.decision = new AiDecision(UUID.randomUUID(), waiting.id(), "rules", "RB-01", "DDoS", 0.6, 3, true, "{}");
        mvc = MockMvcBuilders.standaloneSetup(new IncidentController(commander), new RunbookController(commander),
                        new PostmortemController(commander))
                .setControllerAdvice(new ProblemHandler())
                .build();
    }

    @Test
    void listIncidents_andFilterByStatus() throws Exception {
        mvc.perform(get("/api/v1/incidents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].serverKey").value("web-01"))
                .andExpect(jsonPath("$[0].status").value("AWAITING_APPROVAL"))
                .andExpect(jsonPath("$[0].openedAt").value("2026-11-09T14:03:12Z"));
        mvc.perform(get("/api/v1/incidents").param("status", "RESOLVED"))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void incidentDetails_withStepsAndDecision() throws Exception {
        mvc.perform(get("/api/v1/incidents/{id}", waiting.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.anomalyId").value("an-5521"))
                .andExpect(jsonPath("$.steps[0].action").value("BLOCK_IP"))
                .andExpect(jsonPath("$.steps[0].target").value("203.0.113.7"))
                .andExpect(jsonPath("$.decision.runbookId").value("RB-01"));
    }

    @Test
    void approve_usesTheActorHeader() throws Exception {
        mvc.perform(post("/api/v1/incidents/{id}/approve", waiting.id()).header("X-Actor", "alice.sre"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMEDIATING"));
        org.assertj.core.api.Assertions.assertThat(commander.lastActor).isEqualTo("alice.sre");
    }

    @Test
    void unknownIncident_is404ProblemJson_withATraceId() throws Exception {
        mvc.perform(get("/api/v1/incidents/{id}", UUID.randomUUID()).header("X-Trace-Id", "a1b2c3d4e5f6"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/not-found"))
                .andExpect(jsonPath("$.traceId").value("a1b2c3d4e5f6"))
                .andExpect(header().string("X-Trace-Id", "a1b2c3d4e5f6"));
    }

    @Test
    void wrongState_is409_andBadIdOrStatus_is400() throws Exception {
        commander.approveFails = true;
        mvc.perform(post("/api/v1/incidents/{id}/approve", waiting.id()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/incident-not-awaiting-approval"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{12}")));
        mvc.perform(get("/api/v1/incidents/not-a-uuid")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/incidents").param("status", "SLEEPING")).andExpect(status().isBadRequest());
    }

    @Test
    void runbooks_listCreateGet() throws Exception {
        mvc.perform(post("/api/v1/runbooks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"RB-01\",\"title\":\"DDoS mitigation\",\"content\":\"1. BLOCK_IP\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/runbooks/RB-01"))
                .andExpect(jsonPath("$.code").value("RB-01"));
        mvc.perform(get("/api/v1/runbooks")).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/v1/runbooks/RB-01")).andExpect(jsonPath("$.title").value("DDoS mitigation"));
        mvc.perform(post("/api/v1/runbooks").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void postmortem_missing_is404() throws Exception {
        mvc.perform(get("/api/v1/postmortems/{id}", waiting.id())).andExpect(status().isNotFound());
    }

    /** Just enough facade for the HTTP tests. */
    static class FakeCommander implements CommanderModule {
        final List<Incident> incidents = new ArrayList<>();
        final List<RemediationStep> steps = new ArrayList<>();
        final List<Runbook> runbooks = new ArrayList<>();
        AiDecision decision;
        String lastActor;
        boolean approveFails;

        @Override public Incident openIncident(AnomalyAlert alert) { throw new UnsupportedOperationException(); }
        @Override public List<Incident> listIncidents() { return incidents; }
        @Override public List<Incident> listIncidents(IncidentStatus status) {
            return incidents.stream().filter(i -> i.status() == status).toList();
        }
        @Override public Incident getIncident(UUID id) {
            return incidents.stream().filter(i -> i.id().equals(id)).findFirst()
                    .orElseThrow(() -> new NotFoundException("Incident", id));
        }
        @Override public List<RemediationStep> listSteps(UUID id) { getIncident(id); return steps; }
        @Override public Optional<AiDecision> getDecision(UUID id) { getIncident(id); return Optional.ofNullable(decision); }
        @Override public Incident approve(UUID id, String actor) {
            lastActor = actor;
            if (approveFails) {
                throw new ConflictException(new ErrorType("incident-not-awaiting-approval", "Incident is not awaiting approval", 409), "no");
            }
            return getIncident(id).moveTo(IncidentStatus.REMEDIATING, NOW);
        }
        @Override public Incident reject(UUID id, String actor) { return getIncident(id).moveTo(IncidentStatus.ESCALATED, NOW); }
        @Override public Postmortem getPostmortem(UUID id) { throw new NotFoundException("Post-mortem of incident", id); }
        @Override public List<Runbook> listRunbooks() { return runbooks; }
        @Override public Runbook getRunbook(String code) {
            return runbooks.stream().filter(r -> r.code().equals(code)).findFirst()
                    .orElseThrow(() -> new NotFoundException("Runbook", code));
        }
        @Override public Runbook createRunbook(String code, String title, String content, String actor) {
            Runbook runbook = new Runbook(UUID.randomUUID(), code, title, content);
            runbooks.add(runbook);
            return runbook;
        }
    }
}
