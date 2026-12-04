
CREATE TABLE chaos_scenario (
    id               UUID             PRIMARY KEY,
    name             VARCHAR(255)     NOT NULL,
    type             VARCHAR(32)      NOT NULL,
    intensity        DOUBLE PRECISION NOT NULL,
    duration_s       INTEGER          NOT NULL,
    target_server_id UUID             NOT NULL,
    attacker_ips     TEXT[]           NOT NULL DEFAULT '{}',
    created_at       TIMESTAMPTZ      NOT NULL,
    updated_at       TIMESTAMPTZ      NOT NULL,
    version          BIGINT           NOT NULL DEFAULT 0,

    CONSTRAINT fk_chaos_scenario_target       FOREIGN KEY (target_server_id) REFERENCES server (id) ON DELETE RESTRICT,
    CONSTRAINT uk_chaos_scenario_name         UNIQUE (name),
    CONSTRAINT ck_chaos_scenario_type         CHECK (type IN ('CPU_SPIKE', 'MEMORY_LEAK', 'LATENCY_INJECTION', 'DDOS_FLOOD', 'CRASH')),
    CONSTRAINT ck_chaos_scenario_intensity    CHECK (intensity BETWEEN 0 AND 1),
    CONSTRAINT ck_chaos_scenario_duration     CHECK (duration_s >= 0),
    CONSTRAINT ck_chaos_scenario_attacker_ips CHECK ((type = 'DDOS_FLOOD') = (cardinality(attacker_ips) > 0))
);

CREATE INDEX ix_chaos_scenario_target_server ON chaos_scenario (target_server_id);
