package io.aegisops.commander.llm.ollama;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.commander.llm.api.PlanRequest;
import io.aegisops.core.infra.AnomalyType;
import io.aegisops.core.infra.Severity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Test doubles: no Ollama needed. */
final class Fixtures {

    static final Instant NOW = Instant.parse("2026-12-24T18:00:00Z");
    static final List<String> IPS = List.of("203.0.113.7", "198.51.100.23");

    static final List<Runbook> RUNBOOKS = List.of(
            new Runbook(UUID.randomUUID(), "RB-01", "DDoS mitigation",
                    "When: anomaly type DDOS, IPs flood a server. Steps: BLOCK_IP each suspect IP, STOP_CHAOS, VERIFY requests per second."),
            new Runbook(UUID.randomUUID(), "RB-02", "Memory leak",
                    "When: anomaly type MEMORY_LEAK, memory grows. Steps: ISOLATE the server, RESTART it, VERIFY memory, REINTEGRATE."),
            new Runbook(UUID.randomUUID(), "RB-04", "Server down",
                    "When: anomaly type SERVER_DOWN, the server does not answer. Steps: RESTART the server, VERIFY it is UP."));

    private Fixtures() {
    }

    static PlanRequest ddos() {
        return new PlanRequest(Incident.open("an-1", "web-01", AnomalyType.DDOS, Severity.CRITICAL, NOW), IPS, RUNBOOKS);
    }

    static PlanRequest memoryLeak() {
        return new PlanRequest(Incident.open("an-2", "api-01", AnomalyType.MEMORY_LEAK, Severity.HIGH, NOW), List.of(), RUNBOOKS);
    }

    /** A chat model that answers with the given function of the request, and remembers the requests. */
    static final class FakeChat implements ChatModel {
        final List<ChatRequest> requests = new ArrayList<>();
        Function<ChatRequest, String> answer;

        FakeChat(Function<ChatRequest, String> answer) {
            this.answer = answer;
        }

        @Override
        public ChatResponse doChat(ChatRequest request) {
            requests.add(request);
            return ChatResponse.builder().aiMessage(AiMessage.from(answer.apply(request))).build();
        }

        @Override
        public Set<Capability> supportedCapabilities() {
            return Set.of(Capability.RESPONSE_FORMAT_JSON_SCHEMA);
        }
    }

    /** Bag-of-words embeddings: texts that share words are close. Enough to check that RAG finds the right runbook. */
    static final class WordEmbeddings implements EmbeddingModel {
        private static final int DIMENSION = 64;

        @Override
        public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
            return Response.from(segments.stream().map(s -> vector(s.text())).toList());
        }

        private static Embedding vector(String text) {
            float[] v = new float[DIMENSION];
            for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z_]+")) {
                if (word.length() > 2) {
                    v[Math.floorMod(word.hashCode(), DIMENSION)] += 1;
                }
            }
            return normalized(v);
        }

        private static Embedding normalized(float[] v) {
            double norm = 0;
            for (float x : v) {
                norm += x * x;
            }
            norm = Math.sqrt(norm);
            if (norm > 0) {
                for (int i = 0; i < v.length; i++) {
                    v[i] /= (float) norm;
                }
            }
            return Embedding.from(v);
        }
    }
}
