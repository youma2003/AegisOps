package io.aegisops.commander.llm.ollama;

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlannedStep;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The LLM planner with a fake model: RAG, prompt, structured answer, guardrails. */
class OllamaRemediationPlannerTest {

    private final InMemoryEmbeddingStore<TextSegment> store = new InMemoryEmbeddingStore<>();
    private final RunbookRetriever retriever = new RunbookRetriever(new Fixtures.WordEmbeddings(), store);

    private OllamaRemediationPlanner planner(Fixtures.FakeChat chat) {
        return new OllamaRemediationPlanner(chat, retriever, "llama3.2", 2);
    }

    @Test
    void rag_findsTheDdosRunbookFirst_andIndexesEachRunbookOnce() {
        var found = retriever.closest(OllamaRemediationPlanner.describe(Fixtures.ddos()), Fixtures.RUNBOOKS, 2);
        assertThat(found).first().satisfies(m -> assertThat(m.runbook().code()).isEqualTo("RB-01"));
        int chunks = store.search(dev.langchain4j.store.embedding.EmbeddingSearchRequest.builder()
                .queryEmbedding(new Fixtures.WordEmbeddings().embed("x").content()).maxResults(100).build()).matches().size();
        retriever.closest("again", Fixtures.RUNBOOKS, 2);                         // unchanged runbooks: not re-indexed
        int after = store.search(dev.langchain4j.store.embedding.EmbeddingSearchRequest.builder()
                .queryEmbedding(new Fixtures.WordEmbeddings().embed("x").content()).maxResults(100).build()).matches().size();
        assertThat(after).isEqualTo(chunks).isGreaterThanOrEqualTo(3);
    }

    @Test
    void aGoodAnswer_becomesTheLlmsPlan_andThePromptHoldsTheRetrievedRunbook() {
        var chat = new Fixtures.FakeChat(r -> """
                {"runbookCode":"RB-01","rootCause":"Volumetric DDoS from 2 IPs","confidence":0.85,
                 "steps":[{"action":"BLOCK_IP","target":"203.0.113.7"},{"action":"BLOCK_IP","target":"198.51.100.23"},
                          {"action":"STOP_CHAOS","target":"web-01"},{"action":"VERIFY","target":"web-01"}]}""");

        Plan plan = planner(chat).plan(Fixtures.ddos());

        assertThat(plan.runbookCode()).isEqualTo("RB-01");
        assertThat(plan.fallbackUsed()).isFalse();
        assertThat(plan.model()).isEqualTo("llama3.2");
        assertThat(plan.confidence()).isEqualTo(0.85);
        assertThat(plan.steps()).containsExactly(new PlannedStep(ActionType.BLOCK_IP, "203.0.113.7"),
                new PlannedStep(ActionType.BLOCK_IP, "198.51.100.23"), new PlannedStep(ActionType.STOP_CHAOS, "web-01"),
                new PlannedStep(ActionType.VERIFY, "web-01"));
        assertThat(plan.rawJson()).contains("Volumetric DDoS");

        var request = chat.requests.get(0);
        String prompt = ((UserMessage) request.messages().get(1)).singleText();
        assertThat(prompt).contains("DDOS on server web-01", "203.0.113.7", "--- RB-01: DDoS mitigation");
        String schema = request.responseFormat().jsonSchema().toString();
        assertThat(schema).contains("RB-01", "NONE", "BLOCK_IP", "203.0.113.7", "web-01").doesNotContain("UNBLOCK_IP");
    }

    @Test
    void none_meansEscalate() {
        var chat = new Fixtures.FakeChat(r -> "{\"runbookCode\":\"NONE\",\"rootCause\":\"unknown pattern\",\"confidence\":0.2,\"steps\":[]}");
        Plan plan = planner(chat).plan(Fixtures.ddos());
        assertThat(plan.runbookCode()).isNull();
        assertThat(plan.steps()).isEmpty();
        assertThat(plan.rootCause()).isEqualTo("unknown pattern");
    }

    @Test
    void notJson_orAForbiddenStep_isRefused() {
        assertThatThrownBy(() -> planner(new Fixtures.FakeChat(r -> "Sure! Block everything.")).plan(Fixtures.ddos()))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("JSON");
        assertThatThrownBy(() -> planner(new Fixtures.FakeChat(r -> """
                {"runbookCode":"RB-01","rootCause":"x","confidence":1,"steps":[{"action":"BLOCK_IP","target":"10.0.0.1"},
                 {"action":"VERIFY","target":"web-01"}]}""")).plan(Fixtures.ddos()))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("10.0.0.1");
        assertThatThrownBy(() -> planner(new Fixtures.FakeChat(r -> """
                {"runbookCode":"RB-01","rootCause":"x","confidence":1,"steps":[{"action":"DELETE_DB","target":"web-01"}]}""")).plan(Fixtures.ddos()))
                .isInstanceOf(InvalidPlanException.class).hasMessageContaining("invalid step");
    }

    @Test
    void confidence_isKeptBetween0And1() {
        var chat = new Fixtures.FakeChat(r -> """
                {"runbookCode":"RB-01","rootCause":"x","confidence":7,"steps":[{"action":"BLOCK_IP","target":"203.0.113.7"},
                 {"action":"VERIFY","target":"web-01"}]}""");
        assertThat(planner(chat).plan(Fixtures.ddos()).confidence()).isEqualTo(1.0);
    }
}
