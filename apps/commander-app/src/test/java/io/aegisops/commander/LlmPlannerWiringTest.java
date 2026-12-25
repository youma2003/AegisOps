package io.aegisops.commander;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import io.aegisops.commander.infra.AiDecision;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.IncidentStatus;
import io.aegisops.commander.infra.event.AnomalyAlert;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.aegisops.commander.llm.ollama.ResilientPlanner;
import io.aegisops.commander.service.api.CommanderModule;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static dev.langchain4j.store.embedding.filter.MetadataFilterBuilder.metadataKey;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The LLM planner switched on in the real app, with Ollama unreachable on purpose: commander still plans every
 * incident (the rules take over, and the decision says why). Also checks that Flyway's runbook_chunk table (V6) is the
 * one LangChain4j's pgvector store expects: write, search by vector, delete by runbook.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "aegis.saga.enabled=false",
        "aegis.events.enabled=false",
        "aegisops.security.jwt.secret=a-test-secret-that-is-at-least-32-bytes-long",
        "aegis.llm.ollama.enabled=true",
        "aegis.llm.ollama.base-url=http://localhost:1",          // nothing listens there: the LLM is "down"
        "aegis.llm.ollama.timeout=3s"})
@Testcontainers
class LlmPlannerWiringTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    CommanderModule commander;
    @Autowired
    RemediationPlanner planner;
    @Autowired
    DataSource dataSource;

    @Test
    void theLlmPlannerIsThePlanner_andWhenOllamaIsDown_theRulesPlanTheIncident() {
        assertThat(planner).isInstanceOf(ResilientPlanner.class);

        Incident incident = commander.openIncident(new AnomalyAlert("an-llm-down", "web-01", AnomalyType.DDOS,
                Severity.CRITICAL, Instant.now(), "rps_per_ip", 2400, 500, List.of("203.0.113.7")));

        assertThat(incident.status()).isEqualTo(IncidentStatus.AWAITING_APPROVAL);
        AiDecision decision = commander.getDecision(incident.id()).orElseThrow();
        assertThat(decision.runbookId()).isEqualTo("RB-01");
        assertThat(decision.fallbackUsed()).isTrue();
        assertThat(decision.model()).isEqualTo("rules");
        assertThat(decision.rawJson()).contains("fallbackReason");
    }

    @Test
    void flywaysRunbookChunkTable_fitsLangChain4jsPgVectorStore() {
        PgVectorEmbeddingStore store = PgVectorEmbeddingStore.datasourceBuilder().datasource(dataSource)
                .table("runbook_chunk").dimension(768).createTable(false).skipCreateVectorExtension(true).build();
        float[] v = new float[768];
        v[0] = 1;
        TextSegment chunk = TextSegment.from("BLOCK_IP each suspect IP", Metadata.from(Map.of("runbook", "RB-77")));
        store.add(Embedding.from(v), chunk);

        var found = store.search(EmbeddingSearchRequest.builder().queryEmbedding(Embedding.from(v)).maxResults(1).build()).matches();
        assertThat(found).singleElement().satisfies(m -> {
            assertThat(m.embedded().text()).isEqualTo("BLOCK_IP each suspect IP");
            assertThat(m.embedded().metadata().getString("runbook")).isEqualTo("RB-77");
            assertThat(m.score()).isGreaterThan(0.99);
        });

        store.removeAll(metadataKey("runbook").isEqualTo("RB-77"));
        assertThat(store.search(EmbeddingSearchRequest.builder().queryEmbedding(Embedding.from(v)).maxResults(1).build())
                .matches()).isEmpty();
    }
}
