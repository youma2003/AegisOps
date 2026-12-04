-- shield_db, version 1: the detection rules pushed to shield-engine (record ThresholdRule in shield-infra).
-- Never edit this file once it has run on a shared database: add V2__..., V3__... instead.

CREATE TABLE threshold_rule (
    id            UUID             PRIMARY KEY,
    metric        VARCHAR(32)      NOT NULL,                -- enum Metric, e.g. RPS_PER_IP
    operator      VARCHAR(32)      NOT NULL,                -- enum Operator: GT or LT
    value         DOUBLE PRECISION NOT NULL,                -- the threshold, e.g. 500
    window_s      INTEGER          NOT NULL CHECK (window_s > 0),
    severity      VARCHAR(32)      NOT NULL,                -- enum Severity, e.g. CRITICAL
    anomaly_type  VARCHAR(32)      NOT NULL,                -- enum AnomalyType, e.g. DDOS
    enabled       BOOLEAN          NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ      NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ      NOT NULL DEFAULT now(),
    version       BIGINT           NOT NULL DEFAULT 0       -- optimistic locking (@Version)
);
