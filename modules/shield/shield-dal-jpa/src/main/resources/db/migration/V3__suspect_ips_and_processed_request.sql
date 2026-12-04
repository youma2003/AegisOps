-- shield_db, version 3: what the service layer needs for GetIpReputation and for AI idempotency.
-- Never edit this file once it has run on a shared database: add V4__... instead.

-- AnomalyRecord.suspectIps: the IPs the engine blamed for an anomaly (CriticalAnomalyPayload.suspectIps).
CREATE TABLE anomaly_suspect_ip (
    anomaly_record_id  UUID        NOT NULL REFERENCES anomaly_record (id) ON DELETE CASCADE,
    position           INTEGER     NOT NULL,                -- keeps the engine's order
    ip                 VARCHAR(45) NOT NULL,

    PRIMARY KEY (anomaly_record_id, position)
);

-- GetIpReputation: "how many anomalies blamed this IP in the last 24 hours".
CREATE INDEX ix_anomaly_suspect_ip_ip ON anomaly_suspect_ip (ip);
CREATE INDEX ix_anomaly_record_detected ON anomaly_record (detected_at);

-- ProcessedRequest: one row per idempotencyKey the AI sent (BlockIp, UnblockIp).
CREATE TABLE processed_request (
    id               UUID        PRIMARY KEY,
    idempotency_key  VARCHAR(128) NOT NULL,
    operation        VARCHAR(32) NOT NULL,                 -- BLOCK_IP or UNBLOCK_IP
    result_id        UUID,                                 -- the BlockedIp id for BLOCK_IP
    processed_at     TIMESTAMPTZ NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    version          BIGINT      NOT NULL DEFAULT 0,

    -- The same key twice, even at the same moment, cannot be processed twice.
    CONSTRAINT uk_processed_request_key UNIQUE (idempotency_key)
);
