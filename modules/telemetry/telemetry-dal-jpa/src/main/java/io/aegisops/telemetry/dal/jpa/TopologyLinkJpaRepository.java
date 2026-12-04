package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.infra.LinkType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data access to table {@code topology_link}. Internal to this module: only
 * {@link JpaTopologyLinkRepository} uses it.
 */
interface TopologyLinkJpaRepository extends JpaRepository<TopologyLinkEntity, UUID> {

    List<TopologyLinkEntity> findByFromServerIdOrToServerId(UUID fromServerId, UUID toServerId);

    boolean existsByFromServerIdAndToServerIdAndLinkType(UUID fromServerId, UUID toServerId, LinkType linkType);
}