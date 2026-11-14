package io.aegisops.core.infra.error;

import java.net.URI;

/**
 * One kind of error in the RFC 7807 format: {@code type} URI, short {@code title} and HTTP status.
 * Example: {@code new ErrorType("chaos-already-running", "Chaos already running", 409)}.
 */
public record ErrorType(String slug, String title, int httpStatus) {

    public static final String BASE_URI = "https://aegisops.io/errors/";

    public static final ErrorType NOT_FOUND = new ErrorType("not-found", "Resource not found", 404);
    public static final ErrorType CONFLICT = new ErrorType("conflict", "Conflict", 409);
    public static final ErrorType VALIDATION = new ErrorType("validation", "Invalid request", 400);
    public static final ErrorType FORBIDDEN = new ErrorType("forbidden", "Forbidden", 403);

    public ErrorType {
        if (slug == null || !slug.matches("[a-z0-9]+(-[a-z0-9]+)*")) {
            throw new IllegalArgumentException("slug must be kebab-case, was " + slug);
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("title is required");
        }
        if (httpStatus < 400 || httpStatus > 599) {
            throw new IllegalArgumentException("httpStatus must be 4xx or 5xx, was " + httpStatus);
        }
    }

    public URI uri() {
        return URI.create(BASE_URI + slug);
    }
}
