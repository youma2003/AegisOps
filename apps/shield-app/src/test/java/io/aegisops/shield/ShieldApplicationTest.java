package io.aegisops.shield;

import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.shield.service.impl.ShieldModuleImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import com.jayway.jsonpath.JsonPath;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The assembled shield app starts: every layer is wired (facade → services → JPA / gRPC / Kafka plugs), Flyway
 * migrates a real PostgreSQL (Docker must be running) and Hibernate validates the entities against it.
 * The engine and Kafka are not running here: the app must still start, and a facade call must still succeed.
 */
@SpringBootTest(properties = {
        "aegisops.security.jwt.secret=test-secret-that-is-at-least-32-bytes-long!",
        "aegisops.shield.engine.address=localhost:1",
        "aegisops.shield.engine.deadline=200ms",
        "spring.kafka.bootstrap-servers=localhost:1",
        "aegisops.shield.bootstrap.admin-username=admin",
        "aegisops.shield.bootstrap.admin-password=" + ShieldApplicationTest.ADMIN_PASSWORD
})
@AutoConfigureMockMvc
class ShieldApplicationTest {

	static final String ADMIN_PASSWORD = "first-admin-password-for-tests";

	/** Same image as deploy/docker-compose.yml. Started once for this class, stopped when the JVM exits. */
	@ServiceConnection
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
			DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

	static {
		POSTGRES.start();
	}

	@Autowired
	ShieldModule shield;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	MockMvc mvc;

	@Test
	void theFacadeIsTheLocalImplementation() {
		assertThat(shield).isInstanceOf(ShieldModuleImpl.class);
	}

	@Test
	void flywayRanEveryMigration() {
		Integer latest = jdbc.queryForObject(
				"SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history WHERE success", Integer.class);
		assertThat(latest).isGreaterThanOrEqualTo(4);
	}

	@Test
	void aRuleGoesThroughEveryLayer_evenWithTheEngineDown() {
		ThresholdRule rule = shield.createRule(new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 500, 5,
				Severity.CRITICAL, AnomalyType.DDOS, true), "alice");

		assertThat(shield.getRule(rule.id())).isEqualTo(rule);
		assertThat(shield.listAuditEntries(10)).extracting(AuditEntry::action).contains("RULE_CREATED");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM threshold_rule", Integer.class)).isPositive();
	}

	@Test
	void healthIsPublic_apiIsNot() throws Exception {
		mvc.perform(get("/actuator/health")).andExpect(status().isOk());
		mvc.perform(get("/api/v1/rules"))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	/** The whole REST path on the real database: first admin logs in, creates a rule, finds it in the audit. */
	@Test
	void firstAdminLogsIn_createsARule_andTheAuditKeepsTheTraceId() throws Exception {
		String login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"admin\",\"password\":\"" + ADMIN_PASSWORD + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.roles[0]").value("ADMIN"))
				.andReturn().getResponse().getContentAsString();
		String bearer = "Bearer " + JsonPath.read(login, "$.token");

		mvc.perform(post("/api/v1/rules").header("Authorization", bearer).header("X-Trace-Id", "feedc0ffee12")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"metric\":\"CPU_PERCENT\",\"operator\":\"GT\",\"value\":95,\"windowS\":30,"
								+ "\"severity\":\"HIGH\",\"anomalyType\":\"CPU_SATURATION\"}"))
				.andExpect(status().isCreated())
				.andExpect(header().string("X-Trace-Id", "feedc0ffee12"));

		mvc.perform(get("/api/v1/audit").param("action", "RULE_CREATED").header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[?(@.traceId == 'feedc0ffee12')].actor")
						.value(org.hamcrest.Matchers.contains("admin")));
		mvc.perform(get("/api/v1/audit").param("actor", "SYSTEM").param("action", "USER_CREATED")
						.header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].target").value("admin"))
				.andExpect(jsonPath("$.totalItems").value(1));

		// History endpoint and V4 indexes on the real database; the engine is down here, so stats is a 503
		mvc.perform(get("/api/v1/anomalies").param("serverId", "web-01").param("from", "2026-01-01T00:00:00Z")
						.header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items").isArray());
		mvc.perform(get("/api/v1/engine/stats").header("Authorization", bearer))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.type").value("https://aegisops.io/errors/engine-unavailable"));
	}

	@Test
	void wrongPasswordIs401_andIsAudited() throws Exception {
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"admin\",\"password\":\"wrong-password\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.type").value("https://aegisops.io/errors/invalid-credentials"));
		assertThat(shield.listAuditEntries(50)).extracting(AuditEntry::action).contains("LOGIN_FAILED");
	}
}
