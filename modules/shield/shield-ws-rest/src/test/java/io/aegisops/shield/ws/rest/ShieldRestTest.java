package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.EngineStats;
import io.aegisops.shield.infra.AnomalyRecord;
import io.aegisops.core.infra.page.PageResult;
import io.aegisops.core.infra.page.PageQuery;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.BlockSource;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.AuthToken;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.service.api.UserView;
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
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The REST layer with the real core-ws security, validation and error handling; only the facade is a mock.
 */
@SpringBootTest(classes = ShieldRestTest.TestApp.class, properties = {
        "aegisops.security.jwt.secret=" + ShieldRestTest.SECRET,
        "aegisops.security.public-paths=/api/v1/auth/login",
        "aegisops.shield.rate-limit.login.max-attempts=3"})
@AutoConfigureMockMvc
class ShieldRestTest {

    static final String SECRET = "a-test-secret-that-is-at-least-32-bytes-long";
    static final UUID RULE_ID = UUID.fromString("7f3c1d2e-0000-4000-8000-000000000001");
    static final ThresholdRule RULE = new ThresholdRule(RULE_ID, Metric.RPS_PER_IP, Operator.GT, 500, 5,
            Severity.CRITICAL, AnomalyType.DDOS, true);
    static final String RULE_JSON = """
            {"metric":"RPS_PER_IP","operator":"GT","value":500,"windowS":5,"severity":"CRITICAL","anomalyType":"DDOS"}""";

    @SpringBootApplication
    static class TestApp {
    }

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ShieldModule shield;

    // ---------------- login ----------------

    @Test
    void login_isPublicAndReturnsTheToken() throws Exception {
        when(shield.login("admin", "pw")).thenReturn(
                new AuthToken("eyJ.abc.def", Instant.parse("2026-12-04T22:00:00Z"), Set.of(Role.ADMIN)));

        mvc.perform(from("10.0.0.1", post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"pw\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("eyJ.abc.def"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-04T22:00:00Z"))
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"));
    }

    @Test
    void login_badCredentialsIs401Problem() throws Exception {
        when(shield.login(anyString(), anyString())).thenThrow(new AegisException(
                new ErrorType("invalid-credentials", "Invalid username or password", 401),
                "Invalid username or password"));

        mvc.perform(from("10.0.0.2", post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"nope\"}")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/invalid-credentials"))
                .andExpect(jsonPath("$.traceId").exists());
    }

    @Test
    void login_blankFieldsAre400() throws Exception {
        mvc.perform(from("10.0.0.3", post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("password")));
        verify(shield, never()).login(any(), any());
    }

    @Test
    void login_isRateLimitedPerClientIp() throws Exception {
        when(shield.login(anyString(), anyString())).thenReturn(
                new AuthToken("t", Instant.parse("2026-12-04T22:00:00Z"), Set.of(Role.VIEWER)));
        String body = "{\"username\":\"u\",\"password\":\"p\"}";

        for (int i = 0; i < 3; i++) {
            mvc.perform(from("10.0.0.9", post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(body))).andExpect(status().isOk());
        }
        mvc.perform(from("10.0.0.9", post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/too-many-requests"));
        // another client is not affected
        mvc.perform(from("10.0.0.10", post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(body))).andExpect(status().isOk());
        verify(shield, times(4)).login("u", "p");
    }

    // ---------------- rules ----------------

    @Test
    void rules_needAToken() throws Exception {
        mvc.perform(get("/api/v1/rules")).andExpect(status().isUnauthorized());
        verify(shield, never()).listRules();
    }

    @Test
    void rules_viewerCanRead() throws Exception {
        when(shield.listRules()).thenReturn(List.of(RULE));

        mvc.perform(get("/api/v1/rules").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(RULE_ID.toString()))
                .andExpect(jsonPath("$[0].metric").value("RPS_PER_IP"))
                .andExpect(jsonPath("$[0].windowS").value(5));
    }

    @Test
    void rules_viewerCannotCreate() throws Exception {
        mvc.perform(post("/api/v1/rules").header("Authorization", bearer("vic", "VIEWER"))
                        .contentType(MediaType.APPLICATION_JSON).content(RULE_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/forbidden"));
        verify(shield, never()).createRule(any(), any());
    }

    @Test
    void rules_adminCreates_201WithLocation_actorIsTheTokenSubject() throws Exception {
        RuleRequest expected = new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 500, 5, Severity.CRITICAL,
                AnomalyType.DDOS, true);
        when(shield.createRule(expected, "root")).thenReturn(RULE);

        mvc.perform(post("/api/v1/rules").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(RULE_JSON))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/rules/" + RULE_ID)))
                .andExpect(jsonPath("$.id").value(RULE_ID.toString()));
    }

    @Test
    void rules_missingFieldIs400NamingIt() throws Exception {
        mvc.perform(post("/api/v1/rules").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operator\":\"GT\",\"value\":500,\"windowS\":5,\"severity\":\"CRITICAL\",\"anomalyType\":\"DDOS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("metric")));
        verify(shield, never()).createRule(any(), any());
    }

    @Test
    void rules_windowLongerThanTheEngineAcceptsIs400() throws Exception {
        mvc.perform(post("/api/v1/rules").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RULE_JSON.replace("\"windowS\":5", "\"windowS\":3601")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("windowS")));
        verify(shield, never()).createRule(any(), any());
    }

    @Test
    void rules_unknownEnumIs400() throws Exception {
        mvc.perform(post("/api/v1/rules").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(RULE_JSON.replace("RPS_PER_IP", "BANANAS")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/validation"));
    }

    @Test
    void rules_unknownIdIs404_badIdIs400() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(shield.getRule(unknown)).thenThrow(new NotFoundException("rule", unknown));

        mvc.perform(get("/api/v1/rules/" + unknown).header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/not-found"));
        mvc.perform(get("/api/v1/rules/not-a-uuid").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rules_adminUpdatesAndDeletes() throws Exception {
        when(shield.updateRule(eq(RULE_ID), any(), eq("root"))).thenReturn(RULE);

        mvc.perform(put("/api/v1/rules/" + RULE_ID).header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(RULE_JSON.replace("}", ",\"enabled\":false}")))
                .andExpect(status().isOk());
        verify(shield).updateRule(RULE_ID, new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 500, 5,
                Severity.CRITICAL, AnomalyType.DDOS, false), "root");

        mvc.perform(delete("/api/v1/rules/" + RULE_ID).header("Authorization", bearer("root", "ADMIN")))
                .andExpect(status().isNoContent());
        verify(shield).deleteRule(RULE_ID, "root");
    }

    // ---------------- users ----------------

    static final UUID USER_ID = UUID.fromString("7f3c1d2e-0000-4000-8000-000000000002");
    static final UserView SAM = new UserView(USER_ID, "sam", true, Set.of(Role.SRE));

    @Test
    void users_areAdminOnly() throws Exception {
        mvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
        for (String role : List.of("SRE", "VIEWER")) {
            String token = bearer("sam", role);
            mvc.perform(get("/api/v1/users").header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/users/" + USER_ID).header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/users").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"eve\",\"password\":\"a-long-password\",\"roles\":[\"ADMIN\"]}"))
                    .andExpect(status().isForbidden());
            mvc.perform(put("/api/v1/users/" + USER_ID).header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true,\"roles\":[\"ADMIN\"]}"))
                    .andExpect(status().isForbidden());
            mvc.perform(put("/api/v1/users/" + USER_ID + "/password").header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"a-long-password\"}"))
                    .andExpect(status().isForbidden());
        }
        verify(shield, never()).createUser(any(), any(), any(), any());
        verify(shield, never()).resetUserPassword(any(), any(), any());
    }

    @Test
    void users_adminCreates_201WithLocation_andNoPasswordInTheAnswer() throws Exception {
        when(shield.createUser("sam", "a-long-password", Set.of(Role.SRE), "root")).thenReturn(SAM);

        mvc.perform(post("/api/v1/users").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sam\",\"password\":\"a-long-password\",\"roles\":[\"SRE\"]}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/users/" + USER_ID)))
                .andExpect(jsonPath("$.username").value("sam"))
                .andExpect(jsonPath("$.roles[0]").value("SRE"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void users_badBodiesAre400() throws Exception {
        for (String roles : List.of("", ",\"roles\":[]", ",\"roles\":[null]", ",\"roles\":[\"BOSS\"]")) {
            mvc.perform(post("/api/v1/users").header("Authorization", bearer("root", "ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"sam\",\"password\":\"a-long-password\"" + roles + "}"))
                    .andExpect(status().isBadRequest());
        }
        // a forgotten "enabled" must not silently disable (or enable) the account
        mvc.perform(put("/api/v1/users/" + USER_ID).header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"SRE\"]}"))
                .andExpect(status().isBadRequest());
        verify(shield, never()).createUser(any(), any(), any(), any());
    }

    @Test
    void users_adminUpdatesAndResetsThePassword() throws Exception {
        when(shield.updateUser(USER_ID, false, Set.of(Role.VIEWER), "root")).thenReturn(SAM);

        mvc.perform(put("/api/v1/users/" + USER_ID).header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false,\"roles\":[\"VIEWER\"]}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/users/" + USER_ID + "/password").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"another-long-one\"}"))
                .andExpect(status().isNoContent());

        verify(shield).updateUser(USER_ID, false, Set.of(Role.VIEWER), "root");
        verify(shield).resetUserPassword(USER_ID, "another-long-one", "root");
    }

    // ---------------- blocklist ----------------

    @Test
    void blocklist_adminBlocks_blankServerMeansAll_noTtlMeansPermanent() throws Exception {
        BlockedIp block = new BlockedIp(UUID.randomUUID(), "203.0.113.7", null, "scanning", BlockSource.MANUAL,
                null, Instant.parse("2026-12-04T21:00:00Z"), null);
        when(shield.blockIpManually("203.0.113.7", null, "scanning", 0, "root")).thenReturn(block);

        mvc.perform(post("/api/v1/blocklist").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ip\":\"203.0.113.7\",\"serverId\":\"\",\"reason\":\"scanning\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ip").value("203.0.113.7"))
                .andExpect(jsonPath("$.source").value("MANUAL"));
    }

    @Test
    void blocklist_negativeTtlIs400() throws Exception {
        mvc.perform(post("/api/v1/blocklist").header("Authorization", bearer("root", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ip\":\"203.0.113.7\",\"reason\":\"x\",\"ttlMinutes\":-5}"))
                .andExpect(status().isBadRequest());
        verify(shield, never()).blockIpManually(any(), any(), any(), anyInt(), any());
    }

    @Test
    void blocklist_unblockTakesTheWholeIpFromThePath() throws Exception {
        mvc.perform(delete("/api/v1/blocklist/203.0.113.7").header("Authorization", bearer("root", "ADMIN")))
                .andExpect(status().isNoContent());
        verify(shield).unblockIpManually("203.0.113.7", "root");
    }

    @Test
    void blocklist_sreCanReadButNotUnblock() throws Exception {
        when(shield.listActiveBlocks()).thenReturn(List.of());
        mvc.perform(get("/api/v1/blocklist").header("Authorization", bearer("sam", "SRE")))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/blocklist/203.0.113.7").header("Authorization", bearer("sam", "SRE")))
                .andExpect(status().isForbidden());
        verify(shield, never()).unblockIpManually(any(), any());
    }

    // ---------------- anomalies, audit, engine ----------------

    @Test
    void anomalies_historyWithoutParams_isFirstPageOfEverything() throws Exception {
        when(shield.listAnomalies(null, null, new PageQuery(0, 50)))
                .thenReturn(new PageResult<>(List.of(), 0, 50, 0));
        mvc.perform(get("/api/v1/anomalies").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void anomalies_historyPassesServerFromAndPaging() throws Exception {
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        AnomalyRecord ddos = new AnomalyRecord(UUID.randomUUID(), "an-1", "web-01", AnomalyType.DDOS,
                Severity.CRITICAL, 2400, 500, List.of("203.0.113.7"), Instant.parse("2026-12-02T10:00:00Z"), null);
        when(shield.listAnomalies("web-01", from, new PageQuery(2, 10)))
                .thenReturn(new PageResult<>(List.of(ddos), 2, 10, 21));

        mvc.perform(get("/api/v1/anomalies").param("serverId", "web-01").param("from", "2026-12-01T00:00:00Z")
                        .param("page", "2").param("size", "10").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].anomalyId").value("an-1"))
                .andExpect(jsonPath("$.items[0].suspectIps[0]").value("203.0.113.7"))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.totalItems").value(21))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void anomalies_badFromOrSizeIs400() throws Exception {
        mvc.perform(get("/api/v1/anomalies").param("from", "yesterday").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/anomalies").param("size", "1000").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isBadRequest());
        verify(shield, never()).listAnomalies(any(), any(), any());
    }

    @Test
    void anomalies_activeNeedsServerId() throws Exception {
        mvc.perform(get("/api/v1/anomalies/active").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("serverId")));
        when(shield.listActiveAnomalies("web-01")).thenReturn(List.of());
        mvc.perform(get("/api/v1/anomalies/active").param("serverId", "web-01")
                        .header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isOk());
    }

    @Test
    void audit_isAdminOnly_filtersAndDetailsAreJsonNotAString() throws Exception {
        mvc.perform(get("/api/v1/audit").header("Authorization", bearer("sam", "SRE")))
                .andExpect(status().isForbidden());

        when(shield.searchAuditEntries("root", "RULE_CREATED", new PageQuery(0, 50))).thenReturn(new PageResult<>(
                List.of(new AuditEntry(UUID.randomUUID(), "root", "RULE_CREATED", RULE_ID.toString(),
                        "{\"metric\":\"RPS_PER_IP\"}", "a1b2c3d4e5f6", Instant.parse("2026-12-04T21:00:00Z"))),
                0, 50, 1));
        mvc.perform(get("/api/v1/audit").param("actor", "root").param("action", "RULE_CREATED")
                        .header("Authorization", bearer("root", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].action").value("RULE_CREATED"))
                .andExpect(jsonPath("$.items[0].details.metric").value("RPS_PER_IP"))
                .andExpect(jsonPath("$.totalItems").value(1));
    }

    @Test
    void audit_sizeAbove200Is400() throws Exception {
        mvc.perform(get("/api/v1/audit").param("size", "1000").header("Authorization", bearer("root", "ADMIN")))
                .andExpect(status().isBadRequest());
        verify(shield, never()).searchAuditEntries(any(), any(), any());
    }

    @Test
    void audit_nullDetailsStayNull() throws Exception {
        when(shield.searchAuditEntries(null, null, new PageQuery(0, 5))).thenReturn(new PageResult<>(
                List.of(new AuditEntry(UUID.randomUUID(), "alice", "LOGIN", "alice", null, null,
                        Instant.parse("2026-12-04T21:00:00Z"))), 0, 5, 1));
        mvc.perform(get("/api/v1/audit").param("size", "5").header("Authorization", bearer("root", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].details").value(nullValue()));
    }

    @Test
    void engineStats_forViewers() throws Exception {
        when(shield.getEngineStats()).thenReturn(new EngineStats(2400, 3, 17));
        mvc.perform(get("/api/v1/engine/stats").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventsPerSec").value(2400))
                .andExpect(jsonPath("$.alertsLastHour").value(3))
                .andExpect(jsonPath("$.rulesVersion").value(17));
    }

    @Test
    void engineStats_engineDownIs503() throws Exception {
        when(shield.getEngineStats()).thenThrow(new AegisException(
                new ErrorType("engine-unavailable", "Detection engine unavailable", 503), "no answer"));
        mvc.perform(get("/api/v1/engine/stats").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/engine-unavailable"));
    }

    // ---------------- compliance headers ----------------

    @Test
    void apiAnswersAreNeverCached_errorsIncluded() throws Exception {
        when(shield.listRules()).thenReturn(List.of());
        mvc.perform(get("/api/v1/rules").header("Authorization", bearer("vic", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get("/api/v1/rules"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    // ---------------- helpers ----------------

    private static MockHttpServletRequestBuilder from(String clientIp, MockHttpServletRequestBuilder request) {
        return request.with(r -> {
            r.setRemoteAddr(clientIp);
            return r;
        });
    }

    private static String bearer(String user, String... roles) {
        SecretKeySpec key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("aegisops").subject(user)
                .issuedAt(now).expiresAt(now.plus(1, ChronoUnit.HOURS)).claim("roles", List.of(roles)).build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                claims)).getTokenValue();
    }
}
