package io.aegisops.telemetry.ws.grpc;

import io.aegisops.core.infra.error.AegisException;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/**
 * Error contract of InfraControlService. The gRPC status code tells the kind of failure; the trailers carry our
 * exact problem type, so the client (telemetry-service-grpc-cli) rebuilds the same AegisException:
 * <pre>
 * x-error-type    chaos-already-running      (ErrorType slug)
 * x-error-title   Chaos already running
 * x-error-status  409                        (its HTTP status)
 * </pre>
 * Codes: 400 INVALID_ARGUMENT, 401 UNAUTHENTICATED, 403 PERMISSION_DENIED, 404 NOT_FOUND, 409 FAILED_PRECONDITION,
 * 501 UNIMPLEMENTED, 503 UNAVAILABLE, other INTERNAL.
 */
public final class GrpcErrors {

    public static final Metadata.Key<String> TYPE = Metadata.Key.of("x-error-type", Metadata.ASCII_STRING_MARSHALLER);
    public static final Metadata.Key<String> TITLE = Metadata.Key.of("x-error-title", Metadata.ASCII_STRING_MARSHALLER);
    public static final Metadata.Key<String> STATUS = Metadata.Key.of("x-error-status", Metadata.ASCII_STRING_MARSHALLER);

    private GrpcErrors() {
    }

    public static StatusRuntimeException toStatus(AegisException e) {
        Metadata trailers = new Metadata();
        trailers.put(TYPE, e.type().slug());
        trailers.put(TITLE, ascii(e.type().title()));
        trailers.put(STATUS, Integer.toString(e.type().httpStatus()));
        return code(e.type().httpStatus()).withDescription(e.detail()).asRuntimeException(trailers);
    }

    static Status code(int httpStatus) {
        return switch (httpStatus) {
            case 400 -> Status.INVALID_ARGUMENT;
            case 401 -> Status.UNAUTHENTICATED;
            case 403 -> Status.PERMISSION_DENIED;
            case 404 -> Status.NOT_FOUND;
            case 409 -> Status.FAILED_PRECONDITION;
            case 501 -> Status.UNIMPLEMENTED;
            case 503 -> Status.UNAVAILABLE;
            default -> Status.INTERNAL;
        };
    }

    /** ASCII metadata cannot carry accents: replace anything else. */
    private static String ascii(String s) {
        return s.replaceAll("[^\\x20-\\x7E]", "?");
    }
}
