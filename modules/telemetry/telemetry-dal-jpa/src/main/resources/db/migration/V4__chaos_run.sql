CREATE TABLE chaos_run (
    id          UUID         PRIMARY KEY,
    scenario_id UUID         NOT NULL,
    chaos_id    VARCHAR(64)  NOT NULL,
    status      VARCHAR(16)  NOT NULL,
    started_by  VARCHAR(255) NOT NULL,
    started_at  TIMESTAMPTZ  NOT NULL,
    stopped_at  TIMESTAMPTZ,
    version     BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT fk_chaos_run_scenario  FOREIGN KEY (scenario_id) REFERENCES chaos_scenario (id) ON DELETE RESTRICT,
    CONSTRAINT ck_chaos_run_status    CHECK (status IN ('RUNNING', 'STOPPED', 'FINISHED', 'FAILED')),
    CONSTRAINT ck_chaos_run_lifecycle CHECK ((status = 'RUNNING') = (stopped_at IS NULL)),
    CONSTRAINT ck_chaos_run_times     CHECK (stopped_at >= started_at)
);

CREATE INDEX ix_chaos_run_scenario ON chaos_run (scenario_id);

CREATE UNIQUE INDEX ux_chaos_run_active_scenario ON chaos_run (scenario_id) WHERE status = 'RUNNING';
CREATE UNIQUE INDEX ux_chaos_run_active_chaos_id ON chaos_run (chaos_id)    WHERE status = 'RUNNING';
