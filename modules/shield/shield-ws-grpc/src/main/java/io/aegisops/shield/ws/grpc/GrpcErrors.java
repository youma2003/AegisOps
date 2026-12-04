package io.aegisops.shield.ws.grpc;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.GrpcErrorKeys;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/**
 * The gRPC side of problem+json: an {@link AegisException} becomes the matching gRPC status, with its error type in
 * the trailers ({@link GrpcErrorKeys}) and its detail as the description. Anything else becomes INTERNAL without
 * details (they are logged with the trace id).
 */
final class GrpcErrors {

    static final Metadata.Key<String> TYPE = Metadata.Key.of(GrpcErrorKeys.TYPE, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> TITLE = Metadata.Key.of(GrpcErrorKeys.TITLE, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> STATUS = Metadata.Key.of(GrpcErrorKeys.STATUS, Metadata.ASCII_STRING_MARSHALLER);

    private GrpcErrors() {
    }

    static StatusRuntimeException toStatus(AegisException e) {
        Metadata trailers = new Metadata();
        trailers.put(TYPE, e.type().slug());
        trailers.put(TITLE, ascii(e.type().title()));
        trailers.put(STATUS, Integer.toString(e.type().httpStatus()));
        return codeFor(e.type().httpStatus()).withDescription(e.detail()).asRuntimeException(trailers);
    }

    static StatusRuntimeException internal() {
        return Status.INTERNAL.withDescription("Unexpected error in shield; quote the trace id when reporting it")
                .asRuntimeException();
    }

    /** Same meaning as the HTTP status of the REST answer. */
    static Status codeFor(int httpStatus) {
        return switch (httpStatus) {
            case 400 -> Status.INVALID_ARGUMENT;
            case 401 -> Status.UNAUTHENTICATED;
            case 403 -> Status.PERMISSION_DENIED;
            case 404 -> Status.NOT_FOUND;
            case 409 -> Status.FAILED_PRECONDITION;
            case 429 -> Status.RESOURCE_EXHAUSTED;
            case 503 -> Status.UNAVAILABLE;
            default -> httpStatus >= 500 ? Status.INTERNAL : Status.INVALID_ARGUMENT;
        };
    }

    /** Metadata values must be printable ASCII. */
    private static String ascii(String text) {
        return text.replaceAll("[^\\x20-\\x7E]", "?");
    }
}
