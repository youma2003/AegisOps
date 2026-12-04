package io.aegisops.telemetry.dal;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;

/**
 * The Go probe could not be reached or did not answer in time (503). Thrown by {@link ProbeGateway}
 * implementations; a probe that answers "no" is a {@link io.aegisops.telemetry.infra.ProbeResult} with
 * {@code success=false} instead, not this exception.
 */
public class ProbeUnavailableException extends AegisException {

    public static final ErrorType PROBE_UNAVAILABLE =
            new ErrorType("probe-unavailable", "Probe unavailable", 503);

    public ProbeUnavailableException(String detail, Throwable cause) {
        super(PROBE_UNAVAILABLE, detail, cause);
    }
}
