package io.aegisops.core.infra.error;

/** 409: the request is valid but clashes with the current state (chaos already running, wrong incident state...). */
public class ConflictException extends AegisException {

    public ConflictException(String detail) {
        super(ErrorType.CONFLICT, detail);
    }

    /** With a specific type, e.g. {@code chaos-already-running}. The type must have status 409. */
    public ConflictException(ErrorType type, String detail) {
        super(check409(type), detail);
    }

    private static ErrorType check409(ErrorType type) {
        if (type == null || type.httpStatus() != 409) {
            throw new IllegalArgumentException("ConflictException needs a 409 type, was " + type);
        }
        return type;
    }
}
