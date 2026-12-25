-- V6: RAG over the runbooks (drivers/llm-ollama, M3's niche: LangChain4j + Ollama).
-- Each runbook is cut into chunks; each chunk is embedded (nomic-embed-text, 768 numbers) and stored here, in pgvector.
-- To plan an incident, the chunks closest to its description are found by cosine distance and go into the prompt.
--
-- The columns are the ones LangChain4j's PgVectorEmbeddingStore reads and writes (it does not create the table:
-- createTable=false). metadata (JSON) holds {"runbook": "RB-01", "title": ..., "hash": ...}: llm-ollama re-indexes a
-- runbook when its text changes. No JPA entity: only the LLM driver uses this table, through LangChain4j.

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE runbook_chunk (
    embedding_id UUID PRIMARY KEY,
    embedding    vector(768),
    text         TEXT NULL,
    metadata     JSON NULL
);
