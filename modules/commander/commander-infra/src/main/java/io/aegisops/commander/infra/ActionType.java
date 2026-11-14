package io.aegisops.commander.infra;

import java.util.Optional;

/**
 * One remediation action of a runbook. Each one that changes the system has a compensation,
 * run in reverse order when a later step fails (saga).
 */
public enum ActionType {
    BLOCK_IP, UNBLOCK_IP, ISOLATE, REINTEGRATE, RESTART, STOP_CHAOS, VERIFY;

    /** The action that undoes this one, if any (RESTART, STOP_CHAOS and VERIFY cannot be undone). */
    public Optional<ActionType> compensation() {
        return switch (this) {
            case BLOCK_IP -> Optional.of(UNBLOCK_IP);
            case ISOLATE -> Optional.of(REINTEGRATE);
            default -> Optional.empty();
        };
    }
}
