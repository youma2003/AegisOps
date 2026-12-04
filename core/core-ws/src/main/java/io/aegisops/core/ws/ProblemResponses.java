package io.aegisops.core.ws;

import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.Problem;
import io.aegisops.core.infra.trace.TraceIds;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * Builds {@code application/problem+json} answers, with the current trace id.
 * Used by the exception handler (controllers) and by filters, which answer before any controller runs.
 */
public class ProblemResponses {

    public static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    public static final ErrorType UNAUTHORIZED = new ErrorType("unauthorized", "Authentication required", 401);
    public static final ErrorType METHOD_NOT_ALLOWED = new ErrorType("method-not-allowed", "Method not allowed", 405);
    public static final ErrorType UNSUPPORTED_MEDIA_TYPE =
            new ErrorType("unsupported-media-type", "Unsupported media type", 415);
    public static final ErrorType TOO_MANY_REQUESTS = new ErrorType("too-many-requests", "Too many requests", 429);
    public static final ErrorType INTERNAL = new ErrorType("internal-error", "Internal error", 500);

    private final JsonMapper json;

    public ProblemResponses(JsonMapper json) {
        this.json = json;
    }

    /** The trace id of the current request, or {@code null} outside a request. */
    public static String currentTraceId() {
        return MDC.get(TraceIds.MDC_KEY);
    }

    public static Problem problem(ErrorType type, String detail) {
        return Problem.of(type, detail, currentTraceId());
    }

    public static ResponseEntity<Problem> entity(Problem problem) {
        return ResponseEntity.status(problem.status()).contentType(PROBLEM_JSON).body(problem);
    }

    public static ResponseEntity<Problem> entity(ErrorType type, String detail) {
        return entity(problem(type, detail));
    }

    /** Writes the problem straight to the servlet response (for filters and security handlers). */
    public void write(HttpServletResponse response, ErrorType type, String detail) throws IOException {
        Problem problem = problem(type, detail);
        response.setStatus(problem.status());
        response.setContentType(PROBLEM_JSON.toString());
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), problem);
    }
}
