package io.aegisops.shield.dal.grpc;

/**
 * A call to shield-engine failed: unreachable, too slow, or it answered {@code success = false}.
 * The caller (EngineSyncService) logs it; the next sync sends the full set again.
 */
public class EngineCallException extends RuntimeException {

    public EngineCallException(String message) {
        super(message);
    }

    public EngineCallException(String message, Throwable cause) {
        super(message, cause);
    }
}
