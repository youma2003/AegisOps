package io.aegisops.core.infra.error;

/** 400: a value breaks a domain rule (out of range, blank, wrong combination). */
public class ValidationException extends AegisException {

    public ValidationException(String detail) {
        super(ErrorType.VALIDATION, detail);
    }
}
