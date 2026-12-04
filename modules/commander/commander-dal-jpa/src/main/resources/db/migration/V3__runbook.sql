-- commander_db, V3: the runbook table (record io.aegisops.commander.infra.Runbook).
-- The repair procedures the AI follows (RB-01 DDoS mitigation, RB-02 memory leak...).
-- Their chunks and embeddings (runbook_chunk, pgvector) come later with the RAG, in a new script.
-- Never edit this file once it has run: change the schema with a new script.

CREATE TABLE runbook (
    id          UUID          PRIMARY KEY,
    code        VARCHAR(16)   NOT NULL,
    title       VARCHAR(255)  NOT NULL,
    content     TEXT          NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL,
    updated_at  TIMESTAMPTZ   NOT NULL,
    version     BIGINT        NOT NULL DEFAULT 0,

    -- The readable id used by the AI and the events: unique, and the same format as the record (RB-01, RB-12...).
    -- The unique index also serves findByCode and the listing ordered by code.
    CONSTRAINT uk_runbook_code UNIQUE (code),
    CONSTRAINT ck_runbook_code CHECK (code ~ '^RB-[0-9]{2,}$')
);
