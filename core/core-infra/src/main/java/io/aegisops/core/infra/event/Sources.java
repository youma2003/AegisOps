package io.aegisops.core.infra.event;

import java.util.Set;

/** Values of {@code source} in the envelope: who produced the event. */
public final class Sources {

    public static final String AEGIS_PROBE = "aegis-probe";
    public static final String TELEMETRY = "telemetry-service";
    public static final String SHIELD = "shield-service";
    public static final String SHIELD_ENGINE = "shield-engine";
    public static final String COMMANDER = "commander-service";

    public static final Set<String> ALL = Set.of(AEGIS_PROBE, TELEMETRY, SHIELD, SHIELD_ENGINE, COMMANDER);

    private Sources() {
    }
}
