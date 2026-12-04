-- commander_db, V2: the remediation_step table (record io.aegisops.commander.infra.RemediationStep).
-- One row per step of an incident's remediation plan; the saga state lives here.
-- Never edit this file once it has run: change the schema with a new script.

CREATE TABLE remediation_step (
    id                   UUID         PRIMARY KEY,
    incident_id          UUID         NOT NULL,
    step_order           INTEGER      NOT NULL,
    action               VARCHAR(32)  NOT NULL,
    target               VARCHAR(64)  NOT NULL,
    status               VARCHAR(16)  NOT NULL,
    compensation_action  VARCHAR(32),
    attempts             INTEGER      NOT NULL DEFAULT 0,
    idempotency_key      VARCHAR(64)  NOT NULL,
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    version              BIGINT       NOT NULL DEFAULT 0,

    -- N steps belong to 1 incident: a step cannot point to an incident that does not exist.
    CONSTRAINT fk_step_incident FOREIGN KEY (incident_id) REFERENCES incident (id),

    -- One step per position in a plan; this unique index also serves "the steps of an incident, in order".
    CONSTRAINT uk_step_incident_order UNIQUE (incident_id, step_order),

    -- Sent with every gRPC call: the same key twice must be executed once.
    CONSTRAINT uk_step_idempotency_key UNIQUE (idempotency_key),

    CONSTRAINT ck_step_order    CHECK (step_order > 0),
    CONSTRAINT ck_step_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_step_action   CHECK (action IN ('BLOCK_IP', 'UNBLOCK_IP', 'ISOLATE', 'REINTEGRATE', 'RESTART', 'STOP_CHAOS', 'VERIFY')),
    CONSTRAINT ck_step_status   CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED', 'COMPENSATED', 'SKIPPED')),

    -- Same rule as ActionType.compensation(): BLOCK_IP is undone by UNBLOCK_IP, ISOLATE by REINTEGRATE,
    -- every other action cannot be undone (NULL). IS NOT DISTINCT FROM compares NULLs as values: a plain "="
    -- with a NULL gives "unknown", and a CHECK lets "unknown" through.
    CONSTRAINT ck_step_compensation CHECK (
        compensation_action IS NOT DISTINCT FROM
            CASE action WHEN 'BLOCK_IP' THEN 'UNBLOCK_IP'
                        WHEN 'ISOLATE'  THEN 'REINTEGRATE' END)
);
