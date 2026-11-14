package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.util.List;
import java.util.UUID;

/**
 * A chaos scenario from the catalogue (table chaos_scenario), e.g. "DDoS on web-01".
 *
 * @param intensity   0..1
 * @param durationS   seconds; 0 means "until someone stops it"
 * @param attackerIps only for {@link ChaosType#DDOS_FLOOD}, empty otherwise
 */
public record ChaosScenario(
        UUID id,
        String name,
        ChaosType type,
        double intensity,
        int durationS,
        UUID targetServerId,
        List<String> attackerIps) {

    public ChaosScenario {
        Checks.notNull(id, "id");
        Checks.notBlank(name, "name");
        Checks.notNull(type, "type");
        Checks.inRange(intensity, 0, 1, "intensity");
        Checks.notNegative(durationS, "durationS");
        Checks.notNull(targetServerId, "targetServerId");
        attackerIps = Checks.ipList(attackerIps, "attackerIps");
        if (type.usesAttackerIps()) {
            Checks.isTrue(!attackerIps.isEmpty(), "a DDOS_FLOOD scenario needs at least one attacker IP");
        } else {
            Checks.isTrue(attackerIps.isEmpty(), "attackerIps are only allowed for DDOS_FLOOD");
        }
    }

    public boolean runsUntilStopped() {
        return durationS == 0;
    }
}
