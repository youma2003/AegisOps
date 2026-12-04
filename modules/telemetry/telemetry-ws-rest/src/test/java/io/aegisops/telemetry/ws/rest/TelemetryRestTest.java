package io.aegisops.telemetry.ws.rest;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Controllers + filters + error handler, with a mocked facade: what the dashboard sees. */
@ExtendWith(MockitoExtension.class)
class TelemetryRestTest {

    private static final String KEY = "test-key-123";
    private static final UUID INCIDENT = UUID.fromString("2b0d6f3e-1111-4000-8000-000000000001");

    @Mock TelemetryModule telemetry;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ServerController(telemetry), new ChaosController(telemetry))
                .setControllerAdvice(new ProblemHandler())
                .addFilters(new TraceIdFilter(), new ApiKeyAuthFilter(Map.of("dashboard", KEY)))
                .build();
    }

    @Test
    void noOrWrongApiKey_is401ProblemJson() throws Exception {
        mvc.perform(get("/api/v1/servers"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/unauthorized"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        mvc.perform(get("/api/v1/servers").header("X-API-Key", "wrong")).andExpect(status().isUnauthorized());
        verifyNoInteractions(telemetry);
    }

    @Test
    void listServers() throws Exception {
        when(telemetry.listServers()).thenReturn(List.of(
                new ServerView("web-01", "Web 01", "eu-west-1a", ServerStatus.UP, List.of("db-01"))));

        mvc.perform(get("/api/v1/servers").header("X-API-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].serverKey").value("web-01"))
                .andExpect(jsonPath("$[0].status").value("UP"))
                .andExpect(jsonPath("$[0].neighbours[0]").value("db-01"));
    }

    @Test
    void startChaos_is201_andStartedByIsTheApiKeysName() throws Exception {
        Instant now = Instant.parse("2026-12-04T21:00:00Z");
        when(telemetry.startChaos(new StartChaosCommand("DDoS on web-01", "dashboard")))
                .thenReturn(new ChaosRunView("DDoS on web-01", "c-1", ChaosRunStatus.RUNNING, "dashboard", now, null));

        mvc.perform(post("/api/v1/chaos/runs").header("X-API-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioName\":\"DDoS on web-01\",\"startedBy\":\"someone-else\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.chaosId").value("c-1"))
                .andExpect(jsonPath("$.startedBy").value("dashboard"))
                .andExpect(jsonPath("$.startedAt").value("2026-12-04T21:00:00Z"));
    }

    @Test
    void chaosAlreadyRunning_is409_withTheCallersTraceId() throws Exception {
        when(telemetry.startChaos(any()))
                .thenThrow(new ConflictException(new ErrorType("chaos-already-running", "Chaos already running", 409),
                        "web-01 already has a RUNNING chaos"));

        mvc.perform(post("/api/v1/chaos/runs").header("X-API-Key", KEY).header("X-Trace-Id", "a1b2c3d4e5f6")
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

        mvc.perform(post("/api/v1/servers/web-01/isolate").header("X-API-Key", KEY)
                        .header("Idempotency-Key", "inc-1-isolate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentId\":\"" + INCIDENT + "\",\"reason\":\"DDoS detected\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.actionId").value(actionId.toString()));
    }

    @Test
    void isolate_withoutIdempotencyKeyOrIncident_is400() throws Exception {
        String body = "{\"incidentId\":\"" + INCIDENT + "\",\"reason\":\"DDoS\"}";
        mvc.perform(post("/api/v1/servers/web-01/isolate").header("X-API-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Header Idempotency-Key is required"));
        mvc.perform(post("/api/v1/servers/web-01/isolate").header("X-API-Key", KEY).header("Idempotency-Key", "k")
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

        mvc.perform(get("/api/v1/servers/web-99").header("X-API-Key", KEY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("server web-99 not found"));
        mvc.perform(get("/api/v1/servers/web-01/metrics").header("X-API-Key", KEY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/probe-unavailable"));
    }

    @Test
    void stopChaos() throws Exception {
        when(telemetry.stopChaos("web-01")).thenReturn(new ActionOutcome(true, "c-1 stopped", UUID.randomUUID()));

        mvc.perform(post("/api/v1/servers/web-01/chaos/stop").header("X-API-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("c-1 stopped"));
        verify(telemetry).stopChaos("web-01");
    }

    @Test
    void unexpectedError_is500_withoutLeakingTheMessage() throws Exception {
        when(telemetry.listServers()).thenThrow(new IllegalStateException("password=hunter2 in a stack trace"));

        mvc.perform(get("/api/v1/servers").header("X-API-Key", KEY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("hunter2"))));
    }
}
