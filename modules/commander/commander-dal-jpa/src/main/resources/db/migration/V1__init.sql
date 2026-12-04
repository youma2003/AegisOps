-- commander_db, V1: the incident table (record io.aegisops.commander.infra.Incident).
-- Never edit this file once it has run: change the schema with a new script (V2__..., V3__...).

CREATE TABLE incident (
    id           UUID         PRIMARY KEY,
    anomaly_id   VARCHAR(64)  NOT NULL,
    server_key   VARCHAR(64)  NOT NULL,
    type         VARCHAR(32)  NOT NULL,
    severity     VARCHAR(16)  NOT NULL,
    status       VARCHAR(32)  NOT NULL,
    opened_at    TIMESTAMPTZ  NOT NULL,
    resolved_at  TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    version      BIGINT       NOT NULL DEFAULT 0,

    -- One anomaly gives at most one incident: the same alert twice cannot open two incidents (idempotency).
    CONSTRAINT uk_incident_anomaly_id UNIQUE (anomaly_id),

    -- Enums stored as text: the same values as the Java enums.
    CONSTRAINT ck_incident_type     CHECK (type IN ('DDOS', 'MEMORY_LEAK', 'CPU_SATURATION', 'LATENCY_DEGRADATION', 'SERVER_DOWN')),
    CONSTRAINT ck_incident_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_incident_status   CHECK (status IN ('DETECTED', 'DIAGNOSING', 'PLANNED', 'AWAITING_APPROVAL',
                                                      'REMEDIATING', 'VERIFYING', 'COMPENSATING',
                                                      'RESOLVED', 'COMPENSATED', 'FAILED', 'ESCALATED')),

    -- Same rule as the record: resolved_at is set exactly when the incident is closed (terminal status).
    CONSTRAINT ck_incident_resolved CHECK ((status IN ('RESOLVED', 'COMPENSATED', 'ESCALATED')) = (resolved_at IS NOT NULL))
);

-- findByStatus and "newest first" listings (IncidentRepository).
CREATE INDEX ix_incident_status_opened ON incident (status, opened_at DESC);
CREATE INDEX ix_incident_opened        ON incident (opened_at DESC);
