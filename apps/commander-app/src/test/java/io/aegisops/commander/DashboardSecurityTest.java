package io.aegisops.commander;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole app's HTTP door: the dashboard page is open, the API needs a JWT, and the offline demo's sign-in
 * (aegis.demo.local-login) gives an SRE token that the API accepts.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "aegis.saga.enabled=false",
        "aegis.events.enabled=false",
        "aegisops.security.jwt.secret=a-test-secret-that-is-at-least-32-bytes-long",
        "aegis.demo.local-login=true",
        "aegis.demo.local-login-password=correct-horse-battery"})
@AutoConfigureMockMvc
@Testcontainers
class DashboardSecurityTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    MockMvc mvc;

    @Test
    void thePageIsOpen_theApiIsNot() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/incidents")).andExpect(status().isUnauthorized());
    }

    @Test
    void prometheusCanScrapeTheMetrics_withoutAToken() throws Exception {
        String metrics = mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(metrics)
                .contains("application=\"commander-app\"")              // common tag, Grafana filters on it
                .contains("jvm_memory_used_bytes");
    }

    @Test
    void demoSignIn_givesAnSreToken_thatTheApiAccepts() throws Exception {
        mvc.perform(post("/ui/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sre.demo\",\"password\":\"wrong-password-123\"}"))
                .andExpect(status().isUnauthorized());

        String body = mvc.perform(post("/ui/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sre.demo\",\"password\":\"correct-horse-battery\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonMapper.builder().build().readTree(body).get("token").asString();

        mvc.perform(get("/api/v1/incidents").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/runbooks").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }
}
