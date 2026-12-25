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
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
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
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.temporal.ChronoUnit;

/**
 * The HTTP layer with the real core-ws security (JWT, roles VIEWER &lt; SRE &lt; ADMIN) and error handling (problem+json);
 * only the facade is a small fake. Checks the URLs, the JSON, the status codes and who may do what.
 * The business rules are tested in commander-service-impl.
 */
@SpringBootTest(classes = CommanderApiTest.TestApp.class,
        properties = "aegisops.security.jwt.secret=" + CommanderApiTest.SECRET)
@AutoConfigureMockMvc
class CommanderApiTest {

    static final String SECRET = "a-test-secret-that-is-at-least-32-bytes-long";
    private static final Instant NOW = Instant.parse("2026-11-09T14:03:12Z");
    private static final String VIEWER = bearer("victor.viewer", "VIEWER");
    private static final String SRE = bearer("alice.sre", "SRE");
    private static final String ADMIN = bearer("root", "ADMIN");

    @SpringBootApplication
    static class TestApp {
        @Bean
        FakeCommander commander() {
            return new FakeCommander();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    FakeCommander commander;
    private Incident waiting;

    @BeforeEach
    void setUp() {
        commander.reset();
        waiting = Incident.open("an-5521", "web-01", AnomalyType.DDOS, Severity.CRITICAL, NOW)
                .moveTo(IncidentStatus.DIAGNOSING, NOW).moveTo(IncidentStatus.PLANNED, NOW)
                .moveTo(IncidentStatus.AWAITING_APPROVAL, NOW);
        commander.incidents.add(waiting);
        commander.steps.add(RemediationStep.planned(waiting.id(), 1, ActionType.BLOCK_IP, "203.0.113.7"));
        commander.decision = new AiDecision(UUID.randomUUID(), waiting.id(), "rules", "RB-01", "DDoS", 0.6, 3, true, "{}");
    }

    @Test
    void listIncidents_andFilterByStatus() throws Exception {
        mvc.perform(as(VIEWER, get("/api/v1/incidents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].serverKey").value("web-01"))
                .andExpect(jsonPath("$[0].status").value("AWAITING_APPROVAL"))
                .andExpect(jsonPath("$[0].openedAt").value("2026-11-09T14:03:12Z"));
        mvc.perform(as(VIEWER, get("/api/v1/incidents").param("status", "RESOLVED")))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void incidentDetails_withStepsAndDecision() throws Exception {
        mvc.perform(as(VIEWER, get("/api/v1/incidents/{id}", waiting.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.anomalyId").value("an-5521"))
                .andExpect(jsonPath("$.steps[0].action").value("BLOCK_IP"))
                .andExpect(jsonPath("$.steps[0].target").value("203.0.113.7"))
                .andExpect(jsonPath("$.decision.runbookId").value("RB-01"));
    }

    @Test
    void approve_bySre_theActorIsTheTokensUser() throws Exception {
        mvc.perform(as(bearer("alice.sre", "SRE"), post("/api/v1/incidents/{id}/approve", waiting.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMEDIATING"));
        org.assertj.core.api.Assertions.assertThat(commander.lastActor).isEqualTo("alice.sre");
    }

    @Test
    void noToken_is401_aViewerCannotApprove_403_anAdminCan() throws Exception {
        mvc.perform(get("/api/v1/incidents"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(post("/api/v1/incidents/{id}/approve", waiting.id())).andExpect(status().isUnauthorized());
        mvc.perform(as(VIEWER, post("/api/v1/incidents/{id}/approve", waiting.id())))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(as(VIEWER, post("/api/v1/incidents/{id}/reject", waiting.id()))).andExpect(status().isForbidden());
        org.assertj.core.api.Assertions.assertThat(commander.lastActor).isNull();          // nothing reached the facade
        mvc.perform(as(bearer("root", "ADMIN"), post("/api/v1/incidents/{id}/reject", waiting.id())))
                .andExpect(status().isOk());                                                  // ADMIN > SRE
        mvc.perform(get("/api/v1/incidents").header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownIncident_is404ProblemJson_withATraceId() throws Exception {
        mvc.perform(as(VIEWER, get("/api/v1/incidents/{id}", UUID.randomUUID())).header("X-Trace-Id", "a1b2c3d4e5f6"))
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
        mvc.perform(as(SRE, post("/api/v1/incidents/{id}/approve", waiting.id())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/incident-not-awaiting-approval"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{12}")));
        mvc.perform(as(VIEWER, get("/api/v1/incidents/not-a-uuid"))).andExpect(status().isBadRequest());
        mvc.perform(as(VIEWER, get("/api/v1/incidents").param("status", "SLEEPING"))).andExpect(status().isBadRequest());
    }

    @Test
    void runbooks_listCreateGet() throws Exception {
        String json = "{\"code\":\"RB-01\",\"title\":\"DDoS mitigation\",\"content\":\"1. BLOCK_IP\"}";
        mvc.perform(as(SRE, post("/api/v1/runbooks")).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isForbidden());                                           // creating: ADMIN only
        mvc.perform(as(ADMIN, post("/api/v1/runbooks")).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/runbooks/RB-01"))
                .andExpect(jsonPath("$.code").value("RB-01"));
        mvc.perform(as(VIEWER, get("/api/v1/runbooks"))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(as(VIEWER, get("/api/v1/runbooks/RB-01"))).andExpect(jsonPath("$.title").value("DDoS mitigation"));
        mvc.perform(as(ADMIN, post("/api/v1/runbooks")).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void postmortem_missing_is404() throws Exception {
        mvc.perform(as(VIEWER, get("/api/v1/postmortems/{id}", waiting.id()))).andExpect(status().isNotFound());
    }

    private static MockHttpServletRequestBuilder as(String bearer, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", bearer);
    }

    /** A token like the ones shield-app signs: HS256, issuer aegisops, subject = user, roles claim. */
    private static String bearer(String user, String... roles) {
        SecretKeySpec key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("aegisops").subject(user)
                .issuedAt(now).expiresAt(now.plus(1, ChronoUnit.HOURS)).claim("roles", List.of(roles)).build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                claims)).getTokenValue();
    }

    /** Just enough facade for the HTTP tests. */
    static class FakeCommander implements CommanderModule {
        final List<Incident> incidents = new ArrayList<>();
        final List<RemediationStep> steps = new ArrayList<>();
        final List<Runbook> runbooks = new ArrayList<>();
        AiDecision decision;
        String lastActor;
        boolean approveFails;

        void reset() {
            incidents.clear();
            steps.clear();
            runbooks.clear();
            decision = null;
            lastActor = null;
            approveFails = false;
        }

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
        @Override public Incident reject(UUID id, String actor) { lastActor = actor; return getIncident(id).moveTo(IncidentStatus.ESCALATED, NOW); }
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
