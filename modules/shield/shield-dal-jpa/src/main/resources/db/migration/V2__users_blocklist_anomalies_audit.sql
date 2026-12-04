-- shield_db, version 2: users, blocklist, anomaly history and audit trail
-- (records AppUser, BlockedIp, AnomalyRecord and AuditEntry in shield-infra).
-- Never edit this file once it has run on a shared database: add V3__... instead.

-- ---- Users (AppUser) ----

CREATE TABLE app_user (
    id             UUID         PRIMARY KEY,
    username       VARCHAR(64)  NOT NULL,
    password_hash  VARCHAR(100) NOT NULL,                  -- BCrypt, never the password
    enabled        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version        BIGINT       NOT NULL DEFAULT 0,        -- optimistic locking (@Version)

    CONSTRAINT uk_app_user_username UNIQUE (username),
    CONSTRAINT ck_app_user_bcrypt   CHECK (password_hash LIKE '$2%')
);

-- AppUser.roles: one row per role of a user.
CREATE TABLE user_role (
    user_id  UUID        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role     VARCHAR(16) NOT NULL,

    PRIMARY KEY (user_id, role),
    CONSTRAINT ck_user_role_role CHECK (role IN ('ADMIN', 'SRE', 'VIEWER'))
);

-- ---- Blocklist (BlockedIp) ----

CREATE TABLE blocked_ip (
    id           UUID         PRIMARY KEY,
    ip           VARCHAR(45)  NOT NULL,                    -- IPv4 or IPv6 text (45 = longest IPv6 form)
    server_id    VARCHAR(64),                              -- NULL = every server
    reason       VARCHAR(500) NOT NULL,
    source       VARCHAR(16)  NOT NULL,                    -- enum BlockSource
    incident_id  VARCHAR(64),                              -- commander incident, NULL for a manual block
    blocked_at   TIMESTAMPTZ  NOT NULL,
    expires_at   TIMESTAMPTZ,                              -- NULL = permanent
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version      BIGINT       NOT NULL DEFAULT 0,

    -- Same rules as the record.
    CONSTRAINT ck_blocked_ip_source  CHECK (source IN ('MANUAL', 'AI')),
    CONSTRAINT ck_blocked_ip_expires CHECK (expires_at IS NULL OR expires_at > blocked_at),
    CONSTRAINT ck_blocked_ip_ai      CHECK (source <> 'AI' OR (incident_id IS NOT NULL AND incident_id <> ''))
);

-- findActiveByIp (GetIpReputation, unblock) and the expiry sweep.
CREATE INDEX ix_blocked_ip_ip      ON blocked_ip (ip);
CREATE INDEX ix_blocked_ip_expires ON blocked_ip (expires_at);

-- ---- Anomaly history (AnomalyRecord) ----

CREATE TABLE anomaly_record (
    id              UUID             PRIMARY KEY,
    anomaly_id      VARCHAR(64)      NOT NULL,             -- id given by shield-engine, e.g. an-5521
    server_key      VARCHAR(64)      NOT NULL,             -- e.g. web-01
    type            VARCHAR(32)      NOT NULL,             -- enum AnomalyType
    severity        VARCHAR(16)      NOT NULL,             -- enum Severity
    observed_value  DOUBLE PRECISION NOT NULL,
    threshold       DOUBLE PRECISION NOT NULL,
    detected_at     TIMESTAMPTZ      NOT NULL,
    resolved_at     TIMESTAMPTZ,                           -- NULL while still active
    created_at      TIMESTAMPTZ      NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ      NOT NULL DEFAULT now(),
    version         BIGINT           NOT NULL DEFAULT 0,

    -- The same event read twice cannot create two records (idempotent Kafka listener).
    CONSTRAINT uk_anomaly_record_anomaly_id UNIQUE (anomaly_id),
    CONSTRAINT ck_anomaly_record_type     CHECK (type IN ('DDOS', 'MEMORY_LEAK', 'CPU_SATURATION', 'LATENCY_DEGRADATION', 'SERVER_DOWN')),
    CONSTRAINT ck_anomaly_record_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_anomaly_record_resolved CHECK (resolved_at IS NULL OR resolved_at >= detected_at)
);

-- listActiveAnomalies(serverId): open anomalies of a server, newest first.
CREATE INDEX ix_anomaly_record_active ON anomaly_record (server_key, detected_at DESC) WHERE resolved_at IS NULL;

-- ---- Audit trail (AuditEntry), append-only ----

CREATE TABLE audit_entry (
    id        UUID         PRIMARY KEY,
    actor     VARCHAR(64)  NOT NULL,                       -- username or AI_COMMANDER
    action    VARCHAR(64)  NOT NULL,                       -- e.g. BLOCK_IP, RULE_UPDATED, LOGIN
    target    VARCHAR(255),                                -- e.g. an IP or a rule id
    details   JSONB,
    trace_id  VARCHAR(64),
    at        TIMESTAMPTZ  NOT NULL,

    CONSTRAINT ck_audit_entry_details CHECK (details IS NULL OR jsonb_typeof(details) = 'object')
);

-- listAuditEntries(limit): newest first.
CREATE INDEX ix_audit_entry_at ON audit_entry (at DESC);

-- Nobody may edit or delete the trail, not even the application: the database refuses it.
CREATE FUNCTION audit_entry_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_entry is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tr_audit_entry_append_only
    BEFORE UPDATE OR DELETE ON audit_entry
    FOR EACH ROW EXECUTE FUNCTION audit_entry_is_append_only();
