package io.aegisops.telemetry.ws.rest;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.ChaosRunView;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.ServerView;
import io.aegisops.telemetry.api.StartChaosCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import io.aegisops.telemetry.infra.ChaosRunStatus;
import io.aegisops.telemetry.infra.ServerStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP layer with the real core-ws security (JWT, roles VIEWER &lt; SRE &lt; ADMIN) and error handling (problem+json);
 * only the facade is mocked. Checks the URLs, the JSON, the status codes and who may do what.
 */
@SpringBootTest(classes = TelemetryRestTest.TestApp.class, properties = {
        "aegisops.security.jwt.secret=" + TelemetryRestTest.SECRET,
        "aegisops.security.public-paths=/api/v1/probe/**",
        "aegis.security.api-keys.probe=" + TelemetryRestTest.PROBE_KEY,
        "aegis.security.api-keys.unset="})
@AutoConfigureMockMvc
class TelemetryRestTest {

    static final String SECRET = "a-test-secret-that-is-at-least-32-bytes-long";
    static final String PROBE_KEY = "test-key-123";
    private static final String AUTH = "Authorization";
    private static final String VIEWER = bearer("victor.viewer", "VIEWER");
    private static final String SRE = bearer("alice.sre", "SRE");
    private static final String ADMIN = bearer("root", "ADMIN");
    private static final UUID INCIDENT = UUID.fromString("2b0d6f3e-1111-4000-8000-000000000001");

    @SpringBootApplication
    static class TestApp {
    }

    @MockitoBean TelemetryModule telemetry;
    @Autowired MockMvc mvc;

    @Test
    void noOrWrongToken_orAnApiKey_is401ProblemJson() throws Exception {
        mvc.perform(get("/api/v1/servers"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/unauthorized"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        mvc.perform(get("/api/v1/servers").header(AUTH, "Bearer not.a.jwt")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/servers").header("X-API-Key", PROBE_KEY)).andExpect(status().isUnauthorized());
        verifyNoInteractions(telemetry);
    }

    @Test
    void aViewerOnlyReads() throws Exception {
        mvc.perform(get("/api/v1/chaos/scenarios").header(AUTH, VIEWER)).andExpect(status().isOk());
        for (String action : List.of("isolate", "reintegrate", "restart")) {
            mvc.perform(remediation(action, VIEWER)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/forbidden"));
        }
    }

    @Test
    void anSreRemediates_butOnlyAnAdminStartsOrStopsChaos() throws Exception {
        for (String action : List.of("isolate", "reintegrate", "restart")) {
            mvc.perform(remediation(action, SRE)).andExpect(status().isOk());
        }
        mvc.perform(post("/api/v1/chaos/runs").header(AUTH, SRE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"scenarioName\":\"DDoS on web-01\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/servers/web-01/chaos/stop").header(AUTH, SRE)).andExpect(status().isForbidden());
        verify(telemetry, never()).startChaos(any());
        verify(telemetry, never()).stopChaos(any());
    }

    /** No endpoint there yet, so a good key gets past the filter to a 404. */
    @Test
    void probePaths_wantTheApiKey_notAToken() throws Exception {
        mvc.perform(post("/api/v1/probe/heartbeat").header("X-API-Key", PROBE_KEY)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/probe/heartbeat").header("X-API-Key", "wrong")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Missing or unknown X-API-Key header"));
        mvc.perform(post("/api/v1/probe/heartbeat").header("X-API-Key", "")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/probe/heartbeat").header(AUTH, ADMIN)).andExpect(status().isUnauthorized());
    }

    @Test
    void listServers() throws Exception {
        when(telemetry.listServers()).thenReturn(List.of(
                new ServerView("web-01", "Web 01", "eu-west-1a", ServerStatus.UP, List.of("db-01"))));

        mvc.perform(get("/api/v1/servers").header(AUTH, VIEWER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].serverKey").value("web-01"))
                .andExpect(jsonPath("$[0].status").value("UP"))
                .andExpect(jsonPath("$[0].neighbours[0]").value("db-01"));
    }

    @Test
    void startChaos_is201_andStartedByIsTheApiKeysName() throws Exception {
        Instant now = Instant.parse("2026-12-04T21:00:00Z");
        when(telemetry.startChaos(new StartChaosCommand("DDoS on web-01", "root")))
                .thenReturn(new ChaosRunView("DDoS on web-01", "c-1", ChaosRunStatus.RUNNING, "root", now, null));

        mvc.perform(post("/api/v1/chaos/runs").header(AUTH, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioName\":\"DDoS on web-01\",\"startedBy\":\"someone-else\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.chaosId").value("c-1"))
                .andExpect(jsonPath("$.startedBy").value("root"))
                .andExpect(jsonPath("$.startedAt").value("2026-12-04T21:00:00Z"));
    }

    @Test
    void chaosAlreadyRunning_is409_withTheCallersTraceId() throws Exception {
        when(telemetry.startChaos(any()))
                .thenThrow(new ConflictException(new ErrorType("chaos-already-running", "Chaos already running", 409),
                        "web-01 already has a RUNNING chaos"));

        mvc.perform(post("/api/v1/chaos/runs").header(AUTH, ADMIN).header("X-Trace-Id", "a1b2c3d4e5f6")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"scenarioName\":\"DDoS on web-01\"}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("X-Trace-Id", "a1b2c3d4e5f6"))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/chaos-already-running"))
                .andExpect(jsonPath("$.detail").value("web-01 already has a RUNNING chaos"))
                .andExpect(jsonPath("$.traceId").value("a1b2c3d4e5f6"));
    }

    @Test
    void isolate_buildsTheCommand_fromPathBodyAndHeader() throws Exception {
        UUID actionId = UUID.randomUUID();
        RemediationCommand expected = new RemediationCommand("web-01", INCIDENT, "DDoS detected", "inc-1-isolate");
        when(telemetry.isolateServer(expected)).thenReturn(new ActionOutcome(true, "web-01 isolated", actionId));

        mvc.perform(post("/api/v1/servers/web-01/isolate").header(AUTH, SRE)
                        .header("Idempotency-Key", "inc-1-isolate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentId\":\"" + INCIDENT + "\",\"reason\":\"DDoS detected\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.actionId").value(actionId.toString()));
    }

    @Test
    void isolate_withoutIdempotencyKeyOrIncident_is400() throws Exception {
        String body = "{\"incidentId\":\"" + INCIDENT + "\",\"reason\":\"DDoS\"}";
        mvc.perform(post("/api/v1/servers/web-01/isolate").header(AUTH, SRE)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Header Idempotency-Key must not be blank"));
        mvc.perform(post("/api/v1/servers/web-01/isolate").header(AUTH, SRE).header("Idempotency-Key", "k")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"DDoS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/validation"));
        verifyNoInteractions(telemetry);
    }

    @Test
    void unknownServer_is404_probeDown_is503() throws Exception {
        when(telemetry.getServer("web-99")).thenThrow(new NotFoundException("server", "web-99"));
        when(telemetry.getLiveMetrics("web-01")).thenThrow(new AegisException(
                new ErrorType("probe-unavailable", "Probe unavailable", 503), "Probe GetSnapshot failed: UNAVAILABLE"));

        mvc.perform(get("/api/v1/servers/web-99").header(AUTH, VIEWER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("server web-99 not found"));
        mvc.perform(get("/api/v1/servers/web-01/metrics").header(AUTH, VIEWER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/probe-unavailable"));
    }

    @Test
    void stopChaos() throws Exception {
        when(telemetry.stopChaos("web-01")).thenReturn(new ActionOutcome(true, "c-1 stopped", UUID.randomUUID()));

        mvc.perform(post("/api/v1/servers/web-01/chaos/stop").header(AUTH, ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("c-1 stopped"));
        verify(telemetry).stopChaos("web-01");
    }

    @Test
    void unexpectedError_is500_withoutLeakingTheMessage() throws Exception {
        when(telemetry.listServers()).thenThrow(new IllegalStateException("password=hunter2 in a stack trace"));

        mvc.perform(get("/api/v1/servers").header(AUTH, VIEWER))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("hunter2"))));
    }

    private static MockHttpServletRequestBuilder remediation(String action, String token) {
        return post("/api/v1/servers/web-01/" + action).header(AUTH, token).header("Idempotency-Key", "k-" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"incidentId\":\"" + INCIDENT + "\",\"reason\":\"test\"}");
    }

    private static String bearer(String user, String... roles) {
        SecretKeySpec key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("aegisops").subject(user)
                .issuedAt(now).expiresAt(now.plus(1, ChronoUnit.HOURS)).claim("roles", List.of(roles)).build();
        return "Bearer " + new NimbusJwtEncoder(new ImmutableSecret<>(key)).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
