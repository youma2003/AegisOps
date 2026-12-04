package io.aegisops.telemetry.infra;

import io.aegisops.core.infra.Checks;

import java.util.UUID;

/**
 * What the Go probe answered to an action (register, stop chaos, restart, isolation).
 * Same fields as {@code ActionResult} in common.proto.
 *
 * <p>{@code success=false} means the probe received the request and refused it (e.g. unknown server).
 * A probe that cannot be reached is an exception instead (ProbeUnavailableException in telemetry-dal-api).
 *
 * @param actionId UUID of the action on the probe side, echoed in logs and audit
 */
public record ProbeResult(boolean success, String message, UUID actionId) {

    public ProbeResult {
        Checks.notBlank(message, "message");
        Checks.notNull(actionId, "actionId");
    }
}
