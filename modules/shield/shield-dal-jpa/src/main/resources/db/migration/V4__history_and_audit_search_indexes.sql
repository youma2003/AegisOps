-- V4: indexes for the history and search endpoints added with shield-ws-rest.
--   GET /api/v1/anomalies?serverId=&from=   (all anomalies of a server, newest first; V2's index covers open ones only)
--   GET /api/v1/audit?actor=&action=        (audit lines of one actor or one action, newest first)

CREATE INDEX ix_anomaly_record_server_detected ON anomaly_record (server_key, detected_at DESC);
CREATE INDEX ix_audit_entry_actor_at  ON audit_entry (actor, at DESC);
CREATE INDEX ix_audit_entry_action_at ON audit_entry (action, at DESC);
