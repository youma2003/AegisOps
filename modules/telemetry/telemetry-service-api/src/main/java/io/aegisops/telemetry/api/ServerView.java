package io.aegisops.telemetry.api;

import io.aegisops.core.infra.Checks;
import io.aegisops.telemetry.infra.ServerStatus;

import java.util.List;

/**
 * A server as seen from outside the module. Same fields as {@code ServerInfo} in infra_control.proto.
 *
 * <p>Differs from {@link io.aegisops.telemetry.infra.Server}: no internal fields (UUID, baselines),
 * and it adds the neighbours read from the topology.
 *
 * @param serverKey  e.g. {@code web-01}
 * @param neighbours server keys linked to this one in the topology; never null (empty when none)
 */
public record ServerView(
        String serverKey,
        String name,
        String zone,
        ServerStatus status,
        List<String> neighbours) {

    public ServerView {
        Checks.notBlank(serverKey, "serverKey");
        Checks.notBlank(name, "name");
        Checks.notBlank(zone, "zone");
        Checks.notNull(status, "status");
        neighbours = Checks.listOf(neighbours, "neighbours");
    }
}
