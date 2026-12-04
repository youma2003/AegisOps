package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.dal.TopologyLinkRepository;
import io.aegisops.telemetry.infra.LinkType;
import io.aegisops.telemetry.infra.TopologyLink;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link TopologyLinkRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link TopologyLinkEntity} and the domain {@link TopologyLink}; nothing JPA leaks out.
 * No transactions here: the boundary belongs to TopologyLinkCrudService.
 */
@Repository
class JpaTopologyLinkRepository implements TopologyLinkRepository {

    private final TopologyLinkJpaRepository jpa;

    JpaTopologyLinkRepository(TopologyLinkJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<TopologyLink> findAll() {
        return jpa.findAll().stream().map(TopologyLinkEntity::toDomain).toList();
    }

    @Override
    public Optional<TopologyLink> findById(UUID id) {
        return jpa.findById(id).map(TopologyLinkEntity::toDomain);
    }

    @Override
    public List<TopologyLink> findByServerId(UUID serverId) {
        return jpa.findByFromServerIdOrToServerId(serverId, serverId).stream()
                .map(TopologyLinkEntity::toDomain)
                .toList();
    }

    @Override
    public boolean exists(UUID fromServerId, UUID toServerId, LinkType linkType) {
        return jpa.existsByFromServerIdAndToServerIdAndLinkType(fromServerId, toServerId, linkType);
    }

    @Override
    public TopologyLink save(TopologyLink link) {
        return jpa.save(TopologyLinkEntity.from(link)).toDomain();
    }

    @Override
    public void deleteById(UUID id) {
        jpa.deleteById(id);
    }
}