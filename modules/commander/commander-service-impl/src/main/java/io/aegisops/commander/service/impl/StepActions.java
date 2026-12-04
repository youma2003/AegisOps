package io.aegisops.commander.service.impl;

import io.aegisops.commander.infra.ActionType;
import io.aegisops.commander.infra.Incident;
import io.aegisops.commander.infra.RemediationStep;
import io.aegisops.shield.service.api.ShieldModule;
import io.aegisops.telemetry.api.ActionOutcome;
import io.aegisops.telemetry.api.RemediationCommand;
import io.aegisops.telemetry.api.TelemetryModule;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Turns one remediation action into a call to the facade of the module that owns it (apex to apex):
 * <pre>
 * BLOCK_IP / UNBLOCK_IP                → ShieldModule.blockIp / unblockIp
 * ISOLATE / REINTEGRATE / RESTART      → TelemetryModule.isolateServer / reintegrateServer / restartServer
 * STOP_CHAOS                           → TelemetryModule.stopChaos
 * </pre>
 * Every call carries the step's idempotency key, so a retry is executed only once by the other service.
 * VERIFY is not an action on another service: {@link RemediationVerifier} handles it.
 */
@Service
class StepActions {

    /** How long an IP blocked by the AI stays blocked (the contract's example: expiresAt = blockedAt + 1 h). */
    static final int BLOCK_TTL_MINUTES = 60;

    private final ShieldModule shield;
    private final TelemetryModule telemetry;

    /** In the app the facades come from the gRPC clients; until they exist, the saga is switched off. */
    @Autowired
    StepActions(ObjectProvider<ShieldModule> shield, ObjectProvider<TelemetryModule> telemetry) {
        this(shield.getIfAvailable(), telemetry.getIfAvailable());
    }

    StepActions(ShieldModule shield, TelemetryModule telemetry) {
        this.shield = shield;
        this.telemetry = telemetry;
    }

    /** True when both facades are there: the saga can run. */
    boolean available() {
        return shield != null && telemetry != null;
    }

    TelemetryModule telemetry() {
        return telemetry;
    }

    /** Runs the step's action. @throws StepFailedException or any exception of the other service when it fails */
    void run(RemediationStep step, Incident incident) {
        execute(step.action(), step.target(), incident, step.idempotencyKey());
    }

    /** Runs the step's undo action (UNBLOCK_IP, REINTEGRATE), with its own idempotency key. */
    void compensate(RemediationStep step, Incident incident) {
        execute(step.compensationAction(), step.target(), incident, step.idempotencyKey() + "-undo");
    }

    private void execute(ActionType action, String target, Incident incident, String idempotencyKey) {
        String reason = "Incident " + incident.id() + " (" + incident.type() + " on " + incident.serverKey() + "): " + action;
        switch (action) {
            case BLOCK_IP -> shield.blockIp(target, incident.serverKey(), reason, incident.id().toString(),
                    BLOCK_TTL_MINUTES, idempotencyKey);
            case UNBLOCK_IP -> shield.unblockIp(target, incident.id().toString(), idempotencyKey);
            case ISOLATE -> check(telemetry.isolateServer(command(target, incident, reason, idempotencyKey)));
            case REINTEGRATE -> check(telemetry.reintegrateServer(command(target, incident, reason, idempotencyKey)));
            case RESTART -> check(telemetry.restartServer(command(target, incident, reason, idempotencyKey)));
            case STOP_CHAOS -> check(telemetry.stopChaos(target));
            case VERIFY -> throw new IllegalArgumentException("VERIFY is checked by RemediationVerifier, not executed");
        }
    }

    private static RemediationCommand command(String server, Incident incident, String reason, String idempotencyKey) {
        return new RemediationCommand(server, incident.id(), reason, idempotencyKey);
    }

    private static void check(ActionOutcome outcome) {
        if (!outcome.success()) {
            throw new StepFailedException(outcome.message());
        }
    }
}
