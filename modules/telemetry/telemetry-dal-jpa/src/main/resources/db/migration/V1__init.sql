CREATE TABLE server (
    id           UUID             PRIMARY KEY,
    server_key   VARCHAR(64)      NOT NULL,
    name         VARCHAR(255)     NOT NULL,
    zone         VARCHAR(64)      NOT NULL,
    status       VARCHAR(16)      NOT NULL,
    baseline_cpu DOUBLE PRECISION NOT NULL,
    baseline_mem DOUBLE PRECISION NOT NULL,
    created_at   TIMESTAMPTZ      NOT NULL,
    updated_at   TIMESTAMPTZ      NOT NULL,
    version      BIGINT           NOT NULL DEFAULT 0,

    CONSTRAINT uk_server_key          UNIQUE (server_key),
    CONSTRAINT ck_server_status       CHECK (status IN ('UP', 'DEGRADED', 'DOWN', 'ISOLATED')),
    CONSTRAINT ck_server_baseline_cpu CHECK (baseline_cpu BETWEEN 0 AND 100),
    CONSTRAINT ck_server_baseline_mem CHECK (baseline_mem BETWEEN 0 AND 100)
);