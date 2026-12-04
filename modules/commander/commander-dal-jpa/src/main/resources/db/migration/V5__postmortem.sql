-- commander_db, V5: the postmortem table (record io.aegisops.commander.infra.Postmortem).
-- The Markdown report the AI writes once an incident is closed: one per incident.
-- Never edit this file once it has run: change the schema with a new script.

CREATE TABLE postmortem (
    id            UUID         PRIMARY KEY,
    incident_id   UUID         NOT NULL,
    markdown      TEXT         NOT NULL,
    generated_at  TIMESTAMPTZ  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0,

    -- 1-1 with incident: the report belongs to an incident that exists, and an incident has at most one.
    CONSTRAINT fk_postmortem_incident FOREIGN KEY (incident_id) REFERENCES incident (id),
    CONSTRAINT uk_postmortem_incident UNIQUE (incident_id),

    CONSTRAINT ck_postmortem_markdown CHECK (length(trim(markdown)) > 0)
);
