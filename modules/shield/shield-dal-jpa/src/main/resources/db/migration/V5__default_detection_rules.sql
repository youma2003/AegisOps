-- shield_db, version 5: the default detection rules, so a new installation detects attacks without any setup.
-- Never edit this file once it has run on a shared database: add V6__... instead.
--
-- Only when the table is empty: a database where an admin already wrote rules keeps exactly those rules.
-- These are ordinary rules: an ADMIN can change, disable or delete them (/api/v1/rules).
-- SERVER_DOWN needs no rule, it is built into shield-engine.

INSERT INTO threshold_rule (id, metric, operator, value, window_s, severity, anomaly_type, enabled)
SELECT CAST(d.id AS UUID), d.metric, 'GT', d.value, d.window_s, d.severity, d.anomaly_type, TRUE
FROM (VALUES
    -- one source IP above 500 requests per second
    ('00000000-0000-4000-8000-000000000501', 'RPS_PER_IP',  500.0,  5, 'CRITICAL', 'DDOS'),
    -- average CPU above 80 %
    ('00000000-0000-4000-8000-000000000502', 'CPU_PERCENT',  80.0, 30, 'HIGH',     'CPU_SATURATION'),
    -- memory growing by more than 10 percentage points per minute
    ('00000000-0000-4000-8000-000000000503', 'MEM_SLOPE',    10.0, 60, 'HIGH',     'MEMORY_LEAK'),
    -- average latency above 500 ms
    ('00000000-0000-4000-8000-000000000504', 'LATENCY_MS',  500.0, 30, 'HIGH',     'LATENCY_DEGRADATION')
) AS d (id, metric, value, window_s, severity, anomaly_type)
WHERE NOT EXISTS (SELECT 1 FROM threshold_rule);
