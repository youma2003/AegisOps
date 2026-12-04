package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.LinkType;
import io.aegisops.telemetry.infra.TopologyLink;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * JPA mapping of table {@code topology_link} (see V2__topology_link.sql). Never leaves this module:
 * callers only see the domain {@link TopologyLink}.
 */
@Entity
@Table(name = "topology_link")
class TopologyLinkEntity {

    @Id
    private UUID id;

    private UUID fromServerId;
    private UUID toServerId;

    @Enumerated(EnumType.STRING)
    private LinkType linkType;

    /** Required by JPA; not for our code. */
    protected TopologyLinkEntity() {
    }

    /** Entity from a domain link. */
    static TopologyLinkEntity from(TopologyLink link) {
        TopologyLinkEntity entity = new TopologyLinkEntity();
        entity.id = link.id();
        entity.fromServerId = link.fromServerId();
        entity.toServerId = link.toServerId();
        entity.linkType = link.linkType();
        return entity;
    }

    TopologyLink toDomain() {
        return new TopologyLink(id, fromServerId, toServerId, linkType);
    }
}