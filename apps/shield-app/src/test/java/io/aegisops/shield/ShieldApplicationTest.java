package io.aegisops.shield;

import java.time.Duration;
import java.time.Clock;
import io.grpc.ManagedChannel;
import io.grpc.InsecureChannelCredentials;
import io.grpc.Grpc;
import io.aegisops.shield.ws.grpc.ShieldGrpcServer;
import io.aegisops.shield.service.grpc.cli.ShieldClientProperties;
import io.aegisops.shield.service.grpc.cli.GrpcShieldModuleClient;
import io.aegisops.shield.infra.BlockedIp;
import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import io.aegisops.shield.infra.AuditEntry;
import io.aegisops.shield.infra.Metric;
import io.aegisops.shield.infra.Operator;
import io.aegisops.shield.infra.ThresholdRule;
import io.aegisops.shield.service.api.RuleRequest;
import io.aegisops.shield.infra.event.ChaosEvent;
import java.util.List;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
        "aegisops.shield.bootstrap.admin-password=" + ShieldApplicationTest.ADMIN_PASSWORD,
        // gRPC on a free port; Kafka is down here, so listeners stay stopped and a publish gives up fast
        "aegisops.shield.grpc.port=0",
        "aegisops.shield.grpc.internal-token=" + ShieldApplicationTest.INTERNAL_TOKEN,
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.producer.properties[max.block.ms]=500"
})
@AutoConfigureMockMvc
class ShieldApplicationTest {

	static final String ADMIN_PASSWORD = "first-admin-password-for-tests";
	static final String INTERNAL_TOKEN = "internal-token-for-tests";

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

	@Autowired
	ShieldGrpcServer grpcServer;

	@Test
	void theFacadeIsTheLocalImplementation() {
		assertThat(shield).isInstanceOf(ShieldModuleImpl.class);
	}

	@Test
	void flywayRanEveryMigration() {
		Integer latest = jdbc.queryForObject(
				"SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history WHERE success", Integer.class);
		assertThat(latest).isGreaterThanOrEqualTo(5);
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

	/** Users on the real database: the admin creates an SRE, who logs in and reads but cannot manage users. */
	@Test
	void adminCreatesAnSre_whoLogsIn_thenIsDisabled() throws Exception {
		String admin = bearer("admin", ADMIN_PASSWORD);
		String created = mvc.perform(post("/api/v1/users").header("Authorization", admin)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"sam\",\"password\":\"sams-long-password\",\"roles\":[\"SRE\"]}"))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		String samUrl = "/api/v1/users/" + JsonPath.read(created, "$.id");

		String sam = bearer("sam", "sams-long-password");
		mvc.perform(get("/api/v1/rules").header("Authorization", sam)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/users").header("Authorization", sam)).andExpect(status().isForbidden());

		mvc.perform(post("/api/v1/users").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"SAM\",\"password\":\"sams-long-password\",\"roles\":[\"SRE\"]}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value("https://aegisops.io/errors/username-taken"));

		mvc.perform(put(samUrl).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
						.content("{\"enabled\":false,\"roles\":[\"SRE\"]}"))
				.andExpect(status().isOk());
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"sam\",\"password\":\"sams-long-password\"}"))
				.andExpect(status().isUnauthorized());
	}

	/** A chaos event delivered twice gives one audit line. */
	@Test
	void chaosEvent_isAuditedOnce() {
		ChaosEvent event = new ChaosEvent("6f1c2e7a-0000-4000-8000-0000000000aa", ChaosEvent.Phase.INJECTED,
				"c-app-test", "sc-1", "web-01", "DDOS_FLOOD", 0.8, List.of("203.0.113.7"), "dashboard");

		assertThat(shield.recordChaos(event)).isTrue();
		assertThat(shield.recordChaos(event)).isFalse();

		assertThat(shield.listAuditEntries(100)).filteredOn(e -> e.action().equals("CHAOS_INJECTED"))
				.singleElement().satisfies(e -> assertThat(e.detailsJson()).contains("c-app-test"));
	}

	private String bearer(String username, String password) throws Exception {
		String login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return "Bearer " + JsonPath.read(login, "$.token");
	}

	@Test
	void wrongPasswordIs401_andIsAudited() throws Exception {
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"admin\",\"password\":\"wrong-password\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.type").value("https://aegisops.io/errors/invalid-credentials"));
		assertThat(shield.listAuditEntries(50)).extracting(AuditEntry::action).contains("LOGIN_FAILED");
	}

	/** The AI's path, exactly as commander will use it: the gRPC client facade against the real server and database. */
	@Test
	void aiBlocksOverGrpc_idempotently_auditedAsTheAi_thenUnblocks() {
		ManagedChannel channel = Grpc.newChannelBuilder("localhost:" + grpcServer.port(),
				InsecureChannelCredentials.create()).build();
		try {
			ShieldModule ai = new GrpcShieldModuleClient(channel,
					new ShieldClientProperties("localhost", Duration.ofSeconds(5), INTERNAL_TOKEN), Clock.systemUTC());

			BlockedIp first = ai.blockIp("198.51.100.23", "web-01", "DDoS from the test", "inc-test-1", 30, "ai-key-1");
			BlockedIp retry = ai.blockIp("198.51.100.23", "web-01", "DDoS from the test", "inc-test-1", 30, "ai-key-1");

			assertThat(retry.id()).as("same idempotency key = same block").isEqualTo(first.id());
			assertThat(ai.getIpReputation("198.51.100.23").blocked()).isTrue();
			assertThat(shield.listAuditEntries(50)).filteredOn(e -> e.action().equals("BLOCK_IP")
					&& "198.51.100.23".equals(e.target())).singleElement()
					.satisfies(e -> assertThat(e.actor()).isEqualTo("AI_COMMANDER"));

			ai.unblockIp("198.51.100.23", "inc-test-1", "ai-key-2");
			assertThat(ai.getIpReputation("198.51.100.23").blocked()).isFalse();

			ShieldModule intruder = new GrpcShieldModuleClient(channel,
					new ShieldClientProperties("localhost", Duration.ofSeconds(5), "wrong"), Clock.systemUTC());
			assertThatThrownBy(() -> intruder.getIpReputation("198.51.100.23"))
					.isInstanceOfSatisfying(AegisException.class,
							e -> assertThat(e.type()).isEqualTo(GrpcShieldModuleClient.SHIELD_CALL_FAILED));
		} finally {
			channel.shutdownNow();
		}
	}
}
