package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A server of the simulated fleet (table server).
 *
 * @param serverKey   readable unique key, e.g. {@code web-01}; this is the {@code serverId} used in gRPC and Kafka
 * @param baselineCpu normal CPU usage in percent, 0..100
 * @param baselineMem normal memory usage in percent, 0..100
 */
public record Server(
        UUID id,
        String serverKey,
        String name,
        String zone,
        ServerStatus status,
        double baselineCpu,
        double baselineMem) {

    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*");

    public Server {
        Checks.notNull(id, "id");
        Checks.notBlank(serverKey, "serverKey");
        Checks.isTrue(KEY.matcher(serverKey).matches(), "serverKey must look like web-01, was " + serverKey);
        Checks.notBlank(name, "name");
        Checks.notBlank(zone, "zone");
        Checks.notNull(status, "status");
        Checks.inRange(baselineCpu, 0, 100, "baselineCpu");
        Checks.inRange(baselineMem, 0, 100, "baselineMem");
    }

    public Server withStatus(ServerStatus newStatus) {
        return new Server(id, serverKey, name, zone, newStatus, baselineCpu, baselineMem);
    }
}
