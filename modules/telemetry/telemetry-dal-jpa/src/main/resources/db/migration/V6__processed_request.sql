-- Remediation requests already executed: a retry with the same idempotency key returns the stored outcome
-- instead of acting twice. Same design as shield's processed_request. Append-only (no version).
CREATE TABLE processed_request (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    operation       VARCHAR(16)  NOT NULL,
    server_key      VARCHAR(64)  NOT NULL,
    success         BOOLEAN      NOT NULL,
    message         VARCHAR(500) NOT NULL,
    action_id       UUID         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,

    CONSTRAINT ck_processed_request_operation CHECK (operation IN ('ISOLATE', 'REINTEGRATE', 'RESTART'))
);
