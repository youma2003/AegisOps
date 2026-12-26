-- Demo fleet and chaos catalogue (telemetry-app only; the schema itself lives in telemetry-dal-jpa).
--
-- Repeatable migration (R__): runs after every versioned one and again only if this file changes, so future
-- V7, V8... are never blocked by it. Idempotent: ON CONFLICT DO NOTHING keeps rows already there (and their status).
-- Disable with spring.flyway.locations=classpath:db/migration (e.g. in production).
--
--        lb-01 ──HTTP──> web-01 ──DB──> db-01
--              └─HTTP──> web-02 ──DB──┘

INSERT INTO server (id, server_key, name, zone, status, baseline_cpu, baseline_mem, created_at, updated_at) VALUES
    ('00000000-0000-4000-8000-000000000001', 'lb-01',  'Load balancer 01', 'eu-west-1a', 'UP', 15, 25, now(), now()),
    ('00000000-0000-4000-8000-000000000002', 'web-01', 'Web server 01',    'eu-west-1a', 'UP', 25, 40, now(), now()),
    ('00000000-0000-4000-8000-000000000003', 'web-02', 'Web server 02',    'eu-west-1b', 'UP', 25, 40, now(), now()),
    ('00000000-0000-4000-8000-000000000004', 'db-01',  'Database 01',      'eu-west-1a', 'UP', 35, 60, now(), now())
ON CONFLICT DO NOTHING;

INSERT INTO topology_link (id, from_server_id, to_server_id, link_type) VALUES
    ('00000000-0000-4000-8000-000000000101', '00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002', 'HTTP'),
    ('00000000-0000-4000-8000-000000000102', '00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000003', 'HTTP'),
    ('00000000-0000-4000-8000-000000000103', '00000000-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000004', 'DB'),
    ('00000000-0000-4000-8000-000000000104', '00000000-0000-4000-8000-000000000003', '00000000-0000-4000-8000-000000000004', 'DB')
ON CONFLICT DO NOTHING;

-- duration_s = 0: runs until stopped (the probe does not tell telemetry yet when a timed chaos ends by itself)
INSERT INTO chaos_scenario (id, name, type, intensity, duration_s, target_server_id, attacker_ips, created_at, updated_at) VALUES
    ('00000000-0000-4000-8000-000000000201', 'DDoS on web-01', 'DDOS_FLOOD', 0.8, 0,
        '00000000-0000-4000-8000-000000000002', ARRAY['203.0.113.7', '198.51.100.23'], now(), now()),
    ('00000000-0000-4000-8000-000000000202', 'CPU spike on db-01', 'CPU_SPIKE', 0.7, 0,
        '00000000-0000-4000-8000-000000000004', '{}', now(), now()),
    ('00000000-0000-4000-8000-000000000203', 'Latency on web-02', 'LATENCY_INJECTION', 0.5, 0,
        '00000000-0000-4000-8000-000000000003', '{}', now(), now()),
    -- +0.5 % of memory per second (30 points per minute; shield's rule: more than 10)
    ('00000000-0000-4000-8000-000000000204', 'Memory leak on db-01', 'MEMORY_LEAK', 0.5, 0,
        '00000000-0000-4000-8000-000000000004', '{}', now(), now())
ON CONFLICT DO NOTHING;
