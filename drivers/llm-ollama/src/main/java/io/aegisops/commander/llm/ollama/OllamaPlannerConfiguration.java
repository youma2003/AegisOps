package io.aegisops.commander.llm.ollama;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import io.aegisops.commander.llm.api.RemediationPlanner;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;

/**
 * Switches the LLM planner on ({@code aegis.llm.ollama.enabled=true}): builds the LangChain4j pieces and registers
 * {@link ResilientPlanner} as THE RemediationPlanner ({@code @Primary}), with the rule-based planner (bean
 * {@code ruleBasedPlanner}, drivers/llm-rules) as its fallback. Off, commander plans with the rules only.
 * Picked up by commander-app's component scan (package io.aegisops.commander).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "aegis.llm.ollama.enabled", havingValue = "true")
@EnableConfigurationProperties(OllamaProperties.class)
public class OllamaPlannerConfiguration {

    private static final Logger log = LoggerFactory.getLogger(OllamaPlannerConfiguration.class);

    /** pgvector table of the runbook chunks: created by commander-dal-jpa's Flyway (V6), never by LangChain4j. */
    static final String CHUNK_TABLE = "runbook_chunk";

    @Bean
    @Primary
    ResilientPlanner llmPlanner(OllamaProperties settings, DataSource dataSource,
                                @Qualifier("ruleBasedPlanner") RemediationPlanner rules,
                                ObjectProvider<MeterRegistry> meters) {
        OllamaChatModel chat = OllamaChatModel.builder()
                .baseUrl(settings.baseUrl())
                .modelName(settings.chatModel())
                .temperature(0.0)                        // the same incident gives the same plan
                .timeout(settings.timeout())
                .maxRetries(0)                           // retries and fallback are ResilientPlanner's job
                .supportedCapabilities(Capability.RESPONSE_FORMAT_JSON_SCHEMA)
                .build();
        OllamaEmbeddingModel embeddings = OllamaEmbeddingModel.builder()
                .baseUrl(settings.baseUrl())
                .modelName(settings.embeddingModel())
                .timeout(settings.timeout())
                .maxRetries(0)
                .build();
        EmbeddingStore<TextSegment> chunks = PgVectorEmbeddingStore.datasourceBuilder()
                .datasource(dataSource)
                .table(CHUNK_TABLE)
                .dimension(settings.dimension())
                .createTable(false)
                .skipCreateVectorExtension(true)
                .build();
        RunbookRetriever retriever = new RunbookRetriever(embeddings, chunks);
        OllamaRemediationPlanner llm = new OllamaRemediationPlanner(chat, retriever, settings.chatModel(), settings.topRunbooks());
        log.info("LLM planner ON: {} at {} (RAG: {} in pgvector table {}), fallback: rules after {}",
                settings.chatModel(), settings.baseUrl(), settings.embeddingModel(), CHUNK_TABLE, settings.timeout());
        warmUp(chat, embeddings, settings);
        return new ResilientPlanner(llm, rules, settings, meters.getIfAvailable());
    }

    /**
     * Loads both models into Ollama's memory in the background: the first call to a cold model can take minutes (the
     * evaluation measured 203 s), far over the time limit, so the first incident would otherwise go to the rules.
     */
    private static void warmUp(OllamaChatModel unused, OllamaEmbeddingModel embeddings, OllamaProperties settings) {
        Thread.ofVirtual().name("llm-warm-up").start(() -> {
            long start = System.nanoTime();
            try {
                embeddings.embed("warm up");
                OllamaChatModel.builder().baseUrl(settings.baseUrl()).modelName(settings.chatModel())
                        .timeout(java.time.Duration.ofMinutes(10)).maxRetries(0).build().chat("Answer OK.");
                log.info("LLM warm-up done in {} s: {} and {} are loaded", (System.nanoTime() - start) / 1_000_000_000,
                        settings.chatModel(), settings.embeddingModel());
            } catch (RuntimeException e) {
                log.warn("LLM warm-up failed ({}): incidents will be planned by the rules until Ollama answers", e.getMessage());
            }
        });
    }
}
