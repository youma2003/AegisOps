package io.aegisops.telemetry.ws.rest;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.Problem;
import io.aegisops.core.infra.trace.TraceIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns exceptions into {@code application/problem+json} (conventions.md): the business layer throws plain
 * AegisExceptions with an ErrorType, and only here do they become HTTP statuses.
 */
@RestControllerAdvice(basePackageClasses = ProblemHandler.class)
public class ProblemHandler {

    static final ErrorType INTERNAL = new ErrorType("internal", "Internal error", 500);

    private static final Logger log = LoggerFactory.getLogger(ProblemHandler.class);

    @ExceptionHandler(AegisException.class)
    ResponseEntity<Problem> aegis(AegisException e) {
        if (e.type().httpStatus() >= 500) {
            log.warn("{}: {}", e.type().slug(), e.detail());
        }
        return respond(Problem.of(e, traceId()));
    }

    /** Unreadable JSON, or a domain check failing while Jackson builds a record. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Problem> unreadable(HttpMessageNotReadableException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof AegisException aegis) {
                return aegis(aegis);
            }
        }
        return respond(Problem.of(ErrorType.VALIDATION, "Request body is missing or not valid JSON", traceId()));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<Problem> missingHeader(MissingRequestHeaderException e) {
        return respond(Problem.of(ErrorType.VALIDATION, "Header " + e.getHeaderName() + " is required", traceId()));
    }

    /** Anything unexpected: logged with its stack trace, the client only gets the trace id to report. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Problem> unexpected(Exception e) {
        String traceId = traceId();
        log.error("Unexpected error, traceId={}", traceId, e);
        return respond(Problem.of(INTERNAL, "Unexpected error, quote traceId " + traceId, traceId));
    }

    private static ResponseEntity<Problem> respond(Problem problem) {
        return ResponseEntity.status(problem.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private static String traceId() {
        return TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY));
    }
}
