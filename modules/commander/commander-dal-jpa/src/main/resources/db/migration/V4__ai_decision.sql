-- commander_db, V4: the ai_decision table (record io.aegisops.commander.infra.AiDecision).
-- What the AI (or the rule-based fallback) decided for an incident: one decision per incident.
-- Never edit this file once it has run: change the schema with a new script.

CREATE TABLE ai_decision (
    id             UUID              PRIMARY KEY,
    incident_id    UUID              NOT NULL,
    model          VARCHAR(64)       NOT NULL,
    runbook_id     VARCHAR(16),
    root_cause     TEXT              NOT NULL,
    confidence     DOUBLE PRECISION  NOT NULL,
    latency_ms     BIGINT            NOT NULL,
    fallback_used  BOOLEAN           NOT NULL,
    raw_json       TEXT,
    created_at     TIMESTAMPTZ       NOT NULL,
    updated_at     TIMESTAMPTZ       NOT NULL,
    version        BIGINT            NOT NULL DEFAULT 0,

    -- 1-1 with incident: the decision belongs to an incident that exists, and an incident has at most one.
    CONSTRAINT fk_decision_incident FOREIGN KEY (incident_id) REFERENCES incident (id),
    CONSTRAINT uk_decision_incident UNIQUE (incident_id),

    CONSTRAINT ck_decision_confidence CHECK (confidence BETWEEN 0 AND 1),
    CONSTRAINT ck_decision_latency    CHECK (latency_ms >= 0),

    -- No runbook matched (escalation) = NULL; otherwise a runbook code. No foreign key to runbook: the fallback
    -- may name a default runbook before the runbooks are loaded, and a decision is kept even if a runbook changes.
    CONSTRAINT ck_decision_runbook CHECK (runbook_id IS NULL OR runbook_id ~ '^RB-[0-9]{2,}$')
);
