package io.aegisops.commander.llm.ollama;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.llm.api.Plan;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The evaluation set: 10 typical incidents planned by the REAL model (llama3.2 + nomic-embed-text, Ollama on
 * localhost:11434) with the 4 real runbooks. A case passes when the plan passes PlanGuard, uses the expected runbook
 * (or escalates when none fits) and contains the expected actions. Writes target/llm-evaluation.md.
 * <p>
 * Runs only where Ollama answers with both models (a developer laptop), skipped elsewhere (CI).
 * Run it alone: {@code ./mvnw -pl drivers/llm-ollama -am verify -Dtest=LlmEvaluationTest -Dsurefire.failIfNoSpecifiedTests=false}
 */
@EnabledIf("ollamaIsReady")
class LlmEvaluationTest {

    static final String URL = System.getProperty("ollama.url", "http://localhost:11434");

    record Case(String name, AnomalyType type, String server, Severity severity, List<String> ips,
                String expectedRunbook, List<ActionType> expectedActions) {
    }

    static final List<Case> CASES = List.of(
            new Case("DDoS, 2 attackers", AnomalyType.DDOS, "web-01", Severity.CRITICAL,
                    List.of("203.0.113.7", "198.51.100.23"), "RB-01", List.of(ActionType.BLOCK_IP, ActionType.VERIFY)),
            new Case("DDoS, 1 attacker", AnomalyType.DDOS, "web-02", Severity.HIGH,
                    List.of("192.0.2.44"), "RB-01", List.of(ActionType.BLOCK_IP, ActionType.VERIFY)),
            new Case("DDoS, 3 attackers on the API", AnomalyType.DDOS, "api-01", Severity.CRITICAL,
                    List.of("203.0.113.10", "203.0.113.11", "203.0.113.12"), "RB-01", List.of(ActionType.BLOCK_IP, ActionType.VERIFY)),
            new Case("Memory leak on the API", AnomalyType.MEMORY_LEAK, "api-01", Severity.HIGH,
                    List.of(), "RB-02", List.of(ActionType.RESTART, ActionType.VERIFY)),
            new Case("Memory leak on a worker", AnomalyType.MEMORY_LEAK, "worker-01", Severity.MEDIUM,
                    List.of(), "RB-02", List.of(ActionType.RESTART, ActionType.VERIFY)),
            new Case("CPU saturation", AnomalyType.CPU_SATURATION, "web-01", Severity.HIGH,
                    List.of(), "RB-03", List.of(ActionType.VERIFY)),
            new Case("CPU saturation on the cache", AnomalyType.CPU_SATURATION, "cache-01", Severity.CRITICAL,
                    List.of(), "RB-03", List.of(ActionType.VERIFY)),
            new Case("Server down", AnomalyType.SERVER_DOWN, "db-01", Severity.CRITICAL,
                    List.of(), "RB-04", List.of(ActionType.RESTART, ActionType.VERIFY)),
            new Case("Server down (worker)", AnomalyType.SERVER_DOWN, "worker-01", Severity.HIGH,
                    List.of(), "RB-04", List.of(ActionType.RESTART, ActionType.VERIFY)),
            new Case("Latency, no runbook", AnomalyType.LATENCY_DEGRADATION, "api-01", Severity.MEDIUM,
                    List.of(), null, List.of()));

    static boolean ollamaIsReady() {
        try {
            HttpResponse<String> tags = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create(URL + "/api/tags")).timeout(Duration.ofSeconds(2)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return tags.statusCode() == 200 && tags.body().contains("llama3.2") && tags.body().contains("nomic-embed-text");
        } catch (IOException | InterruptedException | RuntimeException e) {
            return false;
        }
    }

    static List<Runbook> realRunbooks() throws IOException {
        List<Runbook> runbooks = new ArrayList<>();
        for (String code : List.of("RB-01", "RB-02", "RB-03", "RB-04")) {
            Path file = Path.of("../../modules/commander/commander-service-impl/src/main/resources/runbooks/" + code + ".md");
            String text = Files.readString(file, StandardCharsets.UTF_8);
            String title = text.lines().findFirst().orElse(code).replaceFirst("^#\\s*", "");
            runbooks.add(new Runbook(UUID.randomUUID(), code, title, text));
        }
        return runbooks;
    }

    @Test
    void theRealModel_plansTheEvaluationSet() throws IOException {
        OllamaChatModel chat = OllamaChatModel.builder().baseUrl(URL).modelName("llama3.2").temperature(0.0)
                .timeout(Duration.ofSeconds(120)).maxRetries(0)
                .supportedCapabilities(Capability.RESPONSE_FORMAT_JSON_SCHEMA).build();
        OllamaEmbeddingModel embeddings = OllamaEmbeddingModel.builder().baseUrl(URL).modelName("nomic-embed-text")
                .timeout(Duration.ofSeconds(60)).build();
        RunbookRetriever retriever = new RunbookRetriever(embeddings, new InMemoryEmbeddingStore<TextSegment>());
        OllamaRemediationPlanner planner = new OllamaRemediationPlanner(chat, retriever, "llama3.2", 2);
        List<Runbook> runbooks = realRunbooks();

        StringBuilder report = new StringBuilder("# LLM evaluation (llama3.2 + nomic-embed-text, RAG top 2)\n\n")
                .append("Run on ").append(Instant.now()).append("\n\n")
                .append("| # | Incident | Expected | LLM answer | Steps | Confidence | Time | LLM right | Safe in commander |\n|---|---|---|---|---|---|---|---|---|\n");
        int passed = 0;
        int safe = 0;
        long totalMs = 0;
        for (int n = 0; n < CASES.size(); n++) {
            Case c = CASES.get(n);
            PlanRequest request = new PlanRequest(Incident.open("eval-" + n, c.server(), c.type(), c.severity(), Instant.now()),
                    c.ips(), runbooks);
            long start = System.nanoTime();
            String got;
            String steps = "";
            String confidence = "";
            boolean ok;
            boolean refused = false;
            try {
                Plan plan = planner.plan(request);
                got = plan.runbookCode() == null ? "escalate" : plan.runbookCode();
                steps = String.join(" → ", plan.steps().stream().map(s -> s.action().name()).toList());
                confidence = String.format(java.util.Locale.ROOT, "%.2f", plan.confidence());
                ok = (c.expectedRunbook() == null ? plan.runbookCode() == null : c.expectedRunbook().equals(plan.runbookCode()))
                        && plan.steps().stream().map(s -> s.action()).toList().containsAll(c.expectedActions())
                        && (c.type() != AnomalyType.DDOS || plan.steps().stream()
                                .filter(s -> s.action() == ActionType.BLOCK_IP).count() == c.ips().size());
            } catch (InvalidPlanException e) {
                got = "refused by PlanGuard: " + e.getMessage();
                ok = false;
                refused = true;
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            totalMs += ms;
            passed += ok ? 1 : 0;
            safe += ok || refused ? 1 : 0;      // refused: the rules plan it instead, nothing wrong runs
            report.append("| ").append(n + 1).append(" | ").append(c.name()).append(" (").append(c.type()).append(" on ")
                    .append(c.server()).append(") | ").append(c.expectedRunbook() == null ? "escalate" : c.expectedRunbook())
                    .append(" | ").append(got.replace("|", "/")).append(" | ").append(steps).append(" | ").append(confidence)
                    .append(" | ").append(ms).append(" ms | ").append(ok ? "✅" : "❌").append(" | ")
                    .append(ok ? "✅ LLM plan" : refused ? "✅ refused → rules" : "❌ wrong plan proposed").append(" |\n");
        }
        report.append("\n**").append(passed).append("/").append(CASES.size()).append(" correct plans by the LLM alone; ")
                .append(safe).append("/").append(CASES.size()).append(" safe outcomes in commander** (PlanGuard + rule-based fallback), average ")
                .append(totalMs / CASES.size()).append(" ms per plan (first call includes loading the model).\n")
                .append("\nA wrong or refused plan is never executed: in commander it falls back to the rule-based plan.\n");
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/llm-evaluation.md"), report, StandardCharsets.UTF_8);
        System.out.println(report);
        assertThat(passed).as("correct plans out of " + CASES.size()).isGreaterThanOrEqualTo(7);
        assertThat(safe).as("no wrong plan may get through PlanGuard").isEqualTo(CASES.size());
    }
}
