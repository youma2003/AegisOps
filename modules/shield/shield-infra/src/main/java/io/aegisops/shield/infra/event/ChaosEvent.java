package io.aegisops.shield.infra.event;

import io.aegisops.core.infra.Checks;

import java.util.List;

/**
 * What shield reads of ChaosInjectedEvent / ChaosStoppedEvent on topic aegis.chaos.lifecycle
 * (events/schemas/chaos-lifecycle.schema.json). Produced by telemetry.
 *
 * @param eventId   envelope id, used to ignore a message delivered twice
 * @param phase     which of the two events it is
 * @param type      chaos type as sent, e.g. {@code DDOS_FLOOD} (the list belongs to telemetry)
 * @param intensity 0..1, or {@code null} when not sent
 * @param startedBy who launched it, or {@code null} when not sent
 */
public record ChaosEvent(
        String eventId,
        Phase phase,
        String chaosId,
        String scenarioId,
        String serverId,
        String type,
        Double intensity,
        List<String> attackerIps,
        String startedBy) {

    public enum Phase { INJECTED, STOPPED }

    public ChaosEvent {
        Checks.notBlank(eventId, "eventId");
        Checks.isTrue(eventId.length() <= 64, "eventId must be at most 64 characters");
        Checks.notNull(phase, "phase");
        Checks.notBlank(chaosId, "chaosId");
        Checks.notBlank(scenarioId, "scenarioId");
        Checks.notBlank(serverId, "serverId");
        Checks.notBlank(type, "type");
        if (intensity != null) {
            Checks.inRange(intensity, 0, 1, "intensity");
        }
        attackerIps = Checks.ipList(attackerIps, "attackerIps");
    }
}
