CREATE TABLE topology_link (
    id             UUID        PRIMARY KEY,
    from_server_id UUID        NOT NULL,
    to_server_id   UUID        NOT NULL,
    link_type      VARCHAR(16) NOT NULL,

    CONSTRAINT fk_topology_link_from     FOREIGN KEY (from_server_id) REFERENCES server (id) ON DELETE RESTRICT,
    CONSTRAINT fk_topology_link_to       FOREIGN KEY (to_server_id)   REFERENCES server (id) ON DELETE RESTRICT,
    CONSTRAINT uk_topology_link          UNIQUE (from_server_id, to_server_id, link_type),
    CONSTRAINT ck_topology_link_not_self CHECK (from_server_id <> to_server_id),
    CONSTRAINT ck_topology_link_type     CHECK (link_type IN ('HTTP', 'DB', 'CACHE'))
);

CREATE INDEX ix_topology_link_to_server ON topology_link (to_server_id);