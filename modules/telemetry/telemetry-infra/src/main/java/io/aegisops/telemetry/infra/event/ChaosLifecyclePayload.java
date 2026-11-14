package io.aegisops.telemetry.infra.event;

import io.aegisops.core.infra.Checks;
import io.aegisops.telemetry.infra.ChaosType;

import java.util.List;

/**
 * Payload of ChaosInjectedEvent and ChaosStoppedEvent on topic aegis.chaos.lifecycle
 * (events/schemas/chaos-lifecycle.schema.json). Produced by telemetry.
 *
 * @param chaosId    probe handle, e.g. {@code c-91}
 * @param scenarioId e.g. {@code sc-ddos-web01}
 * @param serverId   server key, e.g. {@code web-01}
 */
public record ChaosLifecyclePayload(
        String chaosId,
        String scenarioId,
        String serverId,
        ChaosType type,
        Double intensity,
        List<String> attackerIps,
        String startedBy) {

    public ChaosLifecyclePayload {
        Checks.notBlank(chaosId, "chaosId");
        Checks.notBlank(scenarioId, "scenarioId");
        Checks.notBlank(serverId, "serverId");
        Checks.notNull(type, "type");
        if (intensity != null) {
            Checks.inRange(intensity, 0, 1, "intensity");
        }
        attackerIps = Checks.ipList(attackerIps, "attackerIps");
    }
}
