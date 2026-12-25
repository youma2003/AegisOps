package io.aegisops.commander.llm.ollama;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code aegis.llm.ollama.*}: the LLM planner (off unless {@code enabled=true}).
 *
 * @param enabled          switch the LLM planner on; off, commander plans with the rules only
 * @param baseUrl          Ollama's address (inside Docker: http://ollama:11434)
 * @param chatModel        the model that proposes the plan
 * @param embeddingModel   the model that turns runbook chunks and incidents into vectors (RAG)
 * @param dimension        size of the vectors of {@code embeddingModel} (nomic-embed-text: 768, column runbook_chunk.embedding)
 * @param timeout          longest wait for one plan; past it, the rule-based plan is used
 * @param topRunbooks      how many runbooks (the closest to the incident) go into the prompt
 * @param failureRate      percentage of failed calls, over the last {@code window} calls, that opens the circuit
 * @param window           number of recent calls the circuit breaker looks at
 * @param openFor          how long an open circuit sends every incident straight to the rules before trying again
 */
@ConfigurationProperties("aegis.llm.ollama")
public record OllamaProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("http://localhost:11434") String baseUrl,
        @DefaultValue("llama3.2") String chatModel,
        @DefaultValue("nomic-embed-text") String embeddingModel,
        @DefaultValue("768") int dimension,
        @DefaultValue("20s") Duration timeout,
        @DefaultValue("2") int topRunbooks,
        @DefaultValue("50") float failureRate,
        @DefaultValue("4") int window,
        @DefaultValue("30s") Duration openFor) {
}
