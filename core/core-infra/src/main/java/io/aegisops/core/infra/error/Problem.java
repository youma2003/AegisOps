package io.aegisops.core.infra.error;

import java.net.URI;

/**
 * Body of an error response, RFC 7807 ({@code application/problem+json}) plus our {@code traceId}.
 * <pre>
 * { "type": "https://aegisops.io/errors/chaos-already-running", "title": "Chaos already running",
 *   "status": 409, "detail": "Server web-01 already has chaos c-91", "traceId": "a1b2c3d4e5f6" }
 * </pre>
 */
public record Problem(URI type, String title, int status, String detail, String traceId) {

    public static Problem of(AegisException e, String traceId) {
        ErrorType t = e.type();
        return new Problem(t.uri(), t.title(), t.httpStatus(), e.detail(), traceId);
    }

    public static Problem of(ErrorType t, String detail, String traceId) {
        return new Problem(t.uri(), t.title(), t.httpStatus(), detail, traceId);
    }
}
