package io.aegisops.core.ws;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.trace.TraceIds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = CoreWsTest.TestApp.class, properties = {
        "aegisops.security.jwt.secret=" + CoreWsTest.SECRET,
        "aegisops.security.public-paths=/open/**"})
@AutoConfigureMockMvc
class CoreWsTest {

    static final String SECRET = "a-test-secret-that-is-at-least-32-bytes-long";

    @SpringBootApplication
    @Import(TestController.class)
    static class TestApp {
    }

    @RestController
    static class TestController {

        @GetMapping("/open/ping")
        String ping() {
            return "pong";
        }

        @GetMapping("/api/v1/viewer")
        @PreAuthorize("hasRole('VIEWER')")
        String viewer(Authentication auth) {
            return auth.getName();
        }

        @GetMapping("/api/v1/admin")
        @PreAuthorize("hasRole('ADMIN')")
        String admin() {
            return "ok";
        }

        @GetMapping("/api/v1/conflict")
        String conflict() {
            throw new ConflictException("Rule already exists");
        }

        @GetMapping("/api/v1/boom")
        String boom() {
            throw new IllegalStateException("database password is hunter2");
        }

        @PostMapping("/api/v1/echo")
        Map<String, Object> echo(@RequestBody Map<String, Object> body) {
            return body;
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void noTokenIs401ProblemWithTraceId() throws Exception {
        mvc.perform(get("/api/v1/viewer"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{12}")))
                .andExpect(header().string(TraceIds.HTTP_HEADER, matchesPattern("[0-9a-f]{12}")));
    }

    @Test
    void publicPathAndHealthNeedNoToken() throws Exception {
        mvc.perform(get("/open/ping")).andExpect(status().isOk()).andExpect(content().string("pong"));
    }

    @Test
    void validTokenPassesAndNameIsSubject() throws Exception {
        mvc.perform(get("/api/v1/viewer").header("Authorization", bearer(token("alice", List.of("VIEWER")))))
                .andExpect(status().isOk())
                .andExpect(content().string("alice"));
    }

    @Test
    void adminInheritsViewer() throws Exception {
        mvc.perform(get("/api/v1/viewer").header("Authorization", bearer(token("root", List.of("ADMIN")))))
                .andExpect(status().isOk());
    }

    @Test
    void sreInheritsViewerButIsNotAdmin() throws Exception {
        String sre = bearer(token("sam", List.of("SRE")));
        mvc.perform(get("/api/v1/viewer").header("Authorization", sre)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin").header("Authorization", sre))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/forbidden"));
    }

    @Test
    void viewerCannotUseAdminEndpoint() throws Exception {
        mvc.perform(get("/api/v1/admin").header("Authorization", bearer(token("alice", List.of("VIEWER")))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
        String expired = encode(SECRET, "aegisops", "alice", List.of("ADMIN"), past, past.plus(1, ChronoUnit.HOURS));
        expectInvalidToken(mvc.perform(get("/api/v1/viewer").header("Authorization", bearer(expired))));
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() throws Exception {
        String forged = encode("another-secret-that-is-also-32-bytes-long!!", "aegisops", "alice",
                List.of("ADMIN"), Instant.now(), Instant.now().plus(1, ChronoUnit.HOURS));
        expectInvalidToken(mvc.perform(get("/api/v1/viewer").header("Authorization", bearer(forged))));
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() throws Exception {
        String foreign = encode(SECRET, "someone-else", "alice", List.of("ADMIN"),
                Instant.now(), Instant.now().plus(1, ChronoUnit.HOURS));
        expectInvalidToken(mvc.perform(get("/api/v1/viewer").header("Authorization", bearer(foreign))));
    }

    @Test
    void garbageTokenIsRejected() throws Exception {
        expectInvalidToken(mvc.perform(get("/api/v1/viewer").header("Authorization", "Bearer not.a.jwt")));
    }

    @Test
    void validIncomingTraceIdIsReused() throws Exception {
        mvc.perform(get("/api/v1/conflict")
                        .header(TraceIds.HTTP_HEADER, "abcdef0123456789")
                        .header("Authorization", bearer(token("alice", List.of("VIEWER")))))
                .andExpect(header().string(TraceIds.HTTP_HEADER, "abcdef0123456789"))
                .andExpect(jsonPath("$.traceId").value("abcdef0123456789"));
    }

    @Test
    void businessErrorKeepsItsTypeAndStatus() throws Exception {
        mvc.perform(get("/api/v1/conflict").header("Authorization", bearer(token("alice", List.of("VIEWER")))))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/conflict"))
                .andExpect(jsonPath("$.detail").value("Rule already exists"));
    }

    @Test
    void unexpectedErrorIs500WithoutInternals() throws Exception {
        mvc.perform(get("/api/v1/boom").header("Authorization", bearer(token("alice", List.of("VIEWER")))))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/internal-error"))
                .andExpect(content().string(not(containsString("hunter2"))));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/api/v1/echo").header("Authorization", bearer(token("alice", List.of("VIEWER"))))
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/validation"));
    }

    @Test
    void unknownRouteIs404Problem() throws Exception {
        mvc.perform(get("/api/v1/nothing-here").header("Authorization", bearer(token("alice", List.of("VIEWER")))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/not-found"));
    }

    private void expectInvalidToken(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")))
                .andExpect(jsonPath("$.type").value("https://aegisops.io/errors/unauthorized"));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String token(String user, List<String> roles) {
        return encode(SECRET, "aegisops", user, roles, Instant.now(), Instant.now().plus(1, ChronoUnit.HOURS));
    }

    static String encode(String secret, String issuer, String user, List<String> roles, Instant iat, Instant exp) {
        SecretKeySpec key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer).subject(user).issuedAt(iat).expiresAt(exp).claim("roles", roles).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
