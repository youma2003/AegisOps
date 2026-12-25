package io.aegisops.commander.llm.ollama;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import io.aegisops.commander.infra.Runbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static dev.langchain4j.store.embedding.filter.MetadataFilterBuilder.metadataKey;

/**
 * RAG over the runbooks (Retrieval-Augmented Generation): instead of trusting what the model remembers, commander
 * looks up the procedures it actually has and puts the closest ones into the prompt.
 * <ol>
 *   <li><b>Index</b>: each runbook is cut into chunks of about 500 characters; each chunk becomes a vector of 768 numbers
 *       (embedding model) and is stored in pgvector (table runbook_chunk) with its runbook code. A runbook is indexed
 *       again only when its text changes (hash in the metadata).</li>
 *   <li><b>Retrieve</b>: the incident's description becomes a vector too; the chunks with the closest vectors (cosine)
 *       name the runbooks that fit best.</li>
 * </ol>
 */
final class RunbookRetriever {

    /** A runbook that fits the incident, how well (0..1), and its chunk that fits best. */
    record Match(Runbook runbook, double score, String excerpt) {
    }

    private static final Logger log = LoggerFactory.getLogger(RunbookRetriever.class);

    private final EmbeddingModel embeddings;
    private final EmbeddingStore<TextSegment> store;
    private final DocumentSplitter splitter = DocumentSplitters.recursive(500, 50);
    private final Map<String, String> indexed = new ConcurrentHashMap<>();       // runbook code → hash of its text

    RunbookRetriever(EmbeddingModel embeddings, EmbeddingStore<TextSegment> store) {
        this.embeddings = embeddings;
        this.store = store;
    }

    /** The {@code top} runbooks closest to {@code query}, best first; indexes new or changed runbooks first. */
    List<Match> closest(String query, List<Runbook> runbooks, int top) {
        index(runbooks);
        Embedding question = embeddings.embed(query).content();
        List<EmbeddingMatch<TextSegment>> found = store.search(EmbeddingSearchRequest.builder()
                .queryEmbedding(question).maxResults(Math.max(top, 1) * 4).build()).matches();

        Map<String, Runbook> byCode = new LinkedHashMap<>();
        runbooks.forEach(r -> byCode.put(r.code(), r));
        Map<String, Match> best = new LinkedHashMap<>();                         // search results come best first
        for (EmbeddingMatch<TextSegment> m : found) {
            String code = m.embedded().metadata().getString("runbook");
            Runbook runbook = byCode.get(code);
            if (runbook != null && !best.containsKey(code)) {
                best.put(code, new Match(runbook, m.score(), m.embedded().text()));
            }
        }
        return best.values().stream().limit(top).toList();
    }

    /** Stores the chunks of every runbook that is new or whose text changed since it was last indexed. */
    synchronized void index(List<Runbook> runbooks) {
        for (Runbook runbook : runbooks) {
            String hash = hash(runbook.title() + "\n" + runbook.content());
            if (hash.equals(indexed.get(runbook.code()))) {
                continue;
            }
            store.removeAll(metadataKey("runbook").isEqualTo(runbook.code()));      // its old chunks, if any
            Metadata metadata = Metadata.from(Map.of("runbook", runbook.code(), "title", runbook.title(), "hash", hash));
            List<TextSegment> chunks = splitter.split(Document.from(runbook.title() + "\n\n" + runbook.content(), metadata));
            store.addAll(embeddings.embedAll(chunks).content(), chunks);
            indexed.put(runbook.code(), hash);
            log.info("RAG: runbook {} indexed in {} chunk(s)", runbook.code(), chunks.size());
        }
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
