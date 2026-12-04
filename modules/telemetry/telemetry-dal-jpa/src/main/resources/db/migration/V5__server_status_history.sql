
CREATE TABLE server_status_history (
    id          UUID         PRIMARY KEY,
    server_id   UUID         NOT NULL,
    old_status  VARCHAR(16)  NOT NULL,
    new_status  VARCHAR(16)  NOT NULL,
    cause       VARCHAR(500) NOT NULL,
    incident_id UUID,
    changed_at  TIMESTAMPTZ  NOT NULL,

    CONSTRAINT fk_server_status_history_server FOREIGN KEY (server_id) REFERENCES server (id) ON DELETE RESTRICT,
    CONSTRAINT ck_server_status_history_old    CHECK (old_status IN ('UP', 'DEGRADED', 'DOWN', 'ISOLATED')),
    CONSTRAINT ck_server_status_history_new    CHECK (new_status IN ('UP', 'DEGRADED', 'DOWN', 'ISOLATED')),
    CONSTRAINT ck_server_status_history_change CHECK (old_status <> new_status)
);

CREATE INDEX ix_server_status_history_server   ON server_status_history (server_id, changed_at);
CREATE INDEX ix_server_status_history_incident ON server_status_history (incident_id, changed_at) WHERE incident_id IS NOT NULL;
