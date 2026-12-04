package io.aegisops.core.infra.error;

/**
 * gRPC trailer keys that carry an {@link AegisException} across a call, so the client can throw the same
 * {@link ErrorType} the server threw (same slug, title and HTTP status as the problem+json of REST).
 * <pre>
 * status: INVALID_ARGUMENT   x-error-type: validation   x-error-title: Invalid request   x-error-status: 400
 * </pre>
 * The status description holds the detail.
 */
public final class GrpcErrorKeys {

    public static final String TYPE = "x-error-type";
    public static final String TITLE = "x-error-title";
    public static final String STATUS = "x-error-status";

    private GrpcErrorKeys() {
    }
}
