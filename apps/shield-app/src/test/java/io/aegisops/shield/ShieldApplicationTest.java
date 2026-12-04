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
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The assembled shield app starts: every layer is wired (facade → services → JPA / gRPC / Kafka plugs), Flyway
 * migrates a real PostgreSQL (Docker must be running) and Hibernate validates the entities against it.
 * The engine and Kafka are not running here: the app must still start, and a facade call must still succeed.
 */
@SpringBootTest(properties = {
        "aegisops.security.jwt.secret=test-secret-that-is-at-least-32-bytes-long!",
        "aegisops.shield.engine.address=localhost:1",
        "aegisops.shield.engine.deadline=200ms",
        "spring.kafka.bootstrap-servers=localhost:1"
})
class ShieldApplicationTest {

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

	@Test
	void theFacadeIsTheLocalImplementation() {
		assertThat(shield).isInstanceOf(ShieldModuleImpl.class);
	}

	@Test
	void flywayRanEveryMigration() {
		Integer latest = jdbc.queryForObject(
				"SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history WHERE success", Integer.class);
		assertThat(latest).isGreaterThanOrEqualTo(3);
	}

	@Test
	void aRuleGoesThroughEveryLayer_evenWithTheEngineDown() {
		ThresholdRule rule = shield.createRule(new RuleRequest(Metric.RPS_PER_IP, Operator.GT, 500, 5,
				Severity.CRITICAL, AnomalyType.DDOS, true), "alice");

		assertThat(shield.getRule(rule.id())).isEqualTo(rule);
		assertThat(shield.listAuditEntries(10)).extracting(AuditEntry::action).contains("RULE_CREATED");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM threshold_rule", Integer.class)).isPositive();
	}
}
