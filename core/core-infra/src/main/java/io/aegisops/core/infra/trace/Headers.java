package io.aegisops.core.infra.trace;

/** Other headers and metadata keys from the contracts (section "Headers / metadata"). */
public final class Headers {

    /** Probe to telemetry REST calls. */
    public static final String API_KEY = "X-API-Key";
    /** gRPC metadata between our own services. */
    public static final String INTERNAL_TOKEN = "x-internal-token";

    private Headers() {
    }
}
