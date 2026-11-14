package io.aegisops.core.infra.error;

import java.util.Objects;

/**
 * Base of every business error. The WS layer (core-ws) turns it into an
 * {@code application/problem+json} response with {@link Problem#of(AegisException, String)}.
 */
public class AegisException extends RuntimeException {

    private final ErrorType type;

    public AegisException(ErrorType type, String detail) {
        super(detail);
        this.type = Objects.requireNonNull(type, "type");
    }

    public AegisException(ErrorType type, String detail, Throwable cause) {
        super(detail, cause);
        this.type = Objects.requireNonNull(type, "type");
    }

    public ErrorType type() {
        return type;
    }

    public String detail() {
        return getMessage();
    }
}
