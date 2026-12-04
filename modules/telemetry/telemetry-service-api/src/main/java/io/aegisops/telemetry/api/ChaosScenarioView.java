package io.aegisops.telemetry.api;

import io.aegisops.core.infra.Checks;
import io.aegisops.telemetry.infra.ChaosType;

import java.util.List;

/**
 * A chaos scenario of the catalogue as seen from outside the module (dashboard).
 *
 * <p>Differs from {@link io.aegisops.telemetry.infra.ChaosScenario}: no database UUIDs; the target is the readable
 * server key.
 *
 * @param name            unique, e.g. {@code "DDoS on web-01"}: this is how a scenario is started
 * @param intensity       0..1
 * @param durationS       seconds; 0 means "until someone stops it"
 * @param targetServerKey e.g. {@code web-01}
 * @param attackerIps     only for {@link ChaosType#DDOS_FLOOD}; never null (empty otherwise)
 */
public record ChaosScenarioView(
        String name,
        ChaosType type,
        double intensity,
        int durationS,
        String targetServerKey,
        List<String> attackerIps) {

    public ChaosScenarioView {
        Checks.notBlank(name, "name");
        Checks.notNull(type, "type");
        Checks.inRange(intensity, 0, 1, "intensity");
        Checks.notNegative(durationS, "durationS");
        Checks.notBlank(targetServerKey, "targetServerKey");
        attackerIps = Checks.ipList(attackerIps, "attackerIps");
    }
}
