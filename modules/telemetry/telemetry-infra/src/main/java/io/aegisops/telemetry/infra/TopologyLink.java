package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.util.UUID;

/** "Server A talks to server B" (table topology_link). Used to find the neighbours of a server. */
public record TopologyLink(UUID id, UUID fromServerId, UUID toServerId, LinkType linkType) {

    public TopologyLink {
        Checks.notNull(id, "id");
        Checks.notNull(fromServerId, "fromServerId");
        Checks.notNull(toServerId, "toServerId");
        Checks.notNull(linkType, "linkType");
        Checks.isTrue(!fromServerId.equals(toServerId), "a server cannot be linked to itself");
    }

    public boolean touches(UUID serverId) {
        return fromServerId.equals(serverId) || toServerId.equals(serverId);
    }
}
