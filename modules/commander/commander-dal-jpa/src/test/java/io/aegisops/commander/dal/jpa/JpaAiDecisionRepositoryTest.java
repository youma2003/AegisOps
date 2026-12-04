package io.aegisops.commander.dal.jpa;

import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.DecidedBy;
import io.aegisops.commander.infra.Incident;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs JpaAiDecisionRepository against a real PostgreSQL (Docker must be running), with Flyway and
 * ddl-auto=validate. A decision needs a stored incident (foreign key), so each test stores one first.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaIncidentRepository.class, JpaAiDecisionRepository.class})
@Testcontainers
class JpaAiDecisionRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    JpaIncidentRepository incidents;

    @Autowired
    JpaAiDecisionRepository decisions;

    @Autowired
    TestEntityManager em;

    @Test
    void saveThenFindByIncidentId_returnsSameDecision() {
        Incident incident = storedIncident("an-llm");
        AiDecision decision = llmDecision(incident, 0.92);
        decisions.save(decision);
        flushAndClear();

        assertThat(decisions.findByIncidentId(incident.id())).contains(decision);
    }

    @Test
    void noDecisionYet_isEmpty() {
        Incident incident = storedIncident("an-none");

        assertThat(decisions.findByIncidentId(incident.id())).isEmpty();
    }

    @Test
    void fallbackDecisionWithoutRunbook_isStoredAsIs() {
        Incident incident = storedIncident("an-fallback");
        AiDecision fallback = new AiDecision(UUID.randomUUID(), incident.id(), "rules", null,
                "LLM down, no runbook matched", 0.0, 0, true, null);
        decisions.save(fallback);
        flushAndClear();

        AiDecision found = decisions.findByIncidentId(incident.id()).orElseThrow();
        assertThat(found).isEqualTo(fallback);
        assertThat(found.decidedBy()).isEqualTo(DecidedBy.FALLBACK);
        assertThat(found.requiresApproval(Severity.CRITICAL)).isTrue();   // confidence 0 < 0.7
    }

    @Test
    void updatingADecision_keepsOneRow() {
        Incident incident = storedIncident("an-update");
        AiDecision first = llmDecision(incident, 0.5);
        decisions.save(first);
        flushAndClear();

        AiDecision revised = new AiDecision(first.id(), incident.id(), first.model(), "RB-01", "DDoS from 3 IPs",
                0.85, 1500, false, first.rawJson());
        decisions.save(revised);
        flushAndClear();

        assertThat(decisions.findByIncidentId(incident.id())).contains(revised);
    }

    @Test
    void secondDecisionForSameIncident_isRejected() {
        Incident incident = storedIncident("an-twice");
        decisions.save(llmDecision(incident, 0.9));

        assertThatThrownBy(() -> decisions.save(llmDecision(incident, 0.8)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void decisionOfUnknownIncident_isRejected() {
        AiDecision orphan = new AiDecision(UUID.randomUUID(), UUID.randomUUID(), "llama3.2", "RB-01",
                "DDoS", 0.9, 1000, false, "{}");

        assertThatThrownBy(() -> decisions.save(orphan)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void badRunbookCode_isRejectedByTheDatabase() {
        Incident incident = storedIncident("an-bad-code");
        // The record does not check the runbook code format: the database CHECK does.
        AiDecision bad = new AiDecision(UUID.randomUUID(), incident.id(), "llama3.2", "DDOS-RUNBOOK",
                "DDoS", 0.9, 1000, false, "{}");

        assertThatThrownBy(() -> decisions.save(bad)).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- helpers ----

    private Incident storedIncident(String anomalyId) {
        return incidents.save(Incident.open(anomalyId, "web-01", AnomalyType.DDOS, Severity.CRITICAL,
                Instant.parse("2026-11-09T14:03:12Z")));
    }

    private static AiDecision llmDecision(Incident incident, double confidence) {
        return new AiDecision(UUID.randomUUID(), incident.id(), "llama3.2", "RB-01",
                "DDoS from 3 IPs on web-01", confidence, 1800, false,
                "{\"runbook\":\"RB-01\",\"steps\":[\"BLOCK_IP\",\"VERIFY\"]}");
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
