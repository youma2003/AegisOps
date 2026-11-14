package io.aegisops.core.infra.error;

/** 404: e.g. {@code new NotFoundException("Server", "web-01")}. */
public class NotFoundException extends AegisException {

    public NotFoundException(String resource, Object id) {
        super(ErrorType.NOT_FOUND, resource + " " + id + " not found");
    }
}
