package io.aegisops.core.ws;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * Turns every exception thrown by a controller into {@code application/problem+json}:
 * business errors ({@link AegisException}) keep their type and status, Spring MVC errors become 400/404/405/415,
 * anything unexpected becomes a 500 that hides the details (they go to the log, with the trace id).
 */
@RestControllerAdvice
public class ProblemExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemExceptionHandler.class);

    @ExceptionHandler(AegisException.class)
    public ResponseEntity<Problem> business(AegisException e) {
        return ProblemResponses.entity(Problem.of(e, ProblemResponses.currentTraceId()));
    }

    /** {@code @Valid} body that breaks a constraint: lists every bad field. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Problem> invalidBody(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(ProblemExceptionHandler::describe)
                .collect(Collectors.joining("; "));
        return ProblemResponses.entity(ErrorType.VALIDATION, detail.isEmpty() ? "Invalid request body" : detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Problem> invalidParameter(HandlerMethodValidationException e) {
        String detail = e.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream()
                        .map(err -> r.getMethodParameter().getParameterName() + ": " + err.getDefaultMessage()))
                .collect(Collectors.joining("; "));
        return ProblemResponses.entity(ErrorType.VALIDATION, detail.isEmpty() ? "Invalid request" : detail);
    }

    /** Body that is not JSON, or a value of the wrong type (e.g. an unknown enum constant). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Problem> unreadable(HttpMessageNotReadableException e) {
        return ProblemResponses.entity(ErrorType.VALIDATION, "Request body is missing or is not valid JSON for this endpoint");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Problem> typeMismatch(MethodArgumentTypeMismatchException e) {
        return ProblemResponses.entity(ErrorType.VALIDATION, "Invalid value for '" + e.getName() + "'");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Problem> missingParameter(MissingServletRequestParameterException e) {
        return ProblemResponses.entity(ErrorType.VALIDATION, "Missing parameter '" + e.getParameterName() + "'");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Problem> noRoute(NoResourceFoundException e) {
        return ProblemResponses.entity(ErrorType.NOT_FOUND, "No endpoint " + e.getResourcePath());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Problem> method(HttpRequestMethodNotSupportedException e) {
        return ProblemResponses.entity(ProblemResponses.METHOD_NOT_ALLOWED,
                "Method " + e.getMethod() + " is not allowed here");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Problem> mediaType(HttpMediaTypeNotSupportedException e) {
        return ProblemResponses.entity(ProblemResponses.UNSUPPORTED_MEDIA_TYPE, "Send the body as application/json");
    }

    /** A {@code @PreAuthorize} refusal inside a controller: same answer as the security filter's 403. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Problem> denied(AccessDeniedException e) {
        return ProblemResponses.entity(ErrorType.FORBIDDEN, SecurityProblemHandlers.FORBIDDEN_DETAIL);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Problem> unauthenticated(AuthenticationException e) {
        return ProblemResponses.entity(ProblemResponses.UNAUTHORIZED, SecurityProblemHandlers.UNAUTHORIZED_DETAIL);
    }

    /** Anything else is our bug: log it whole, answer without internals. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Problem> unexpected(Exception e) {
        log.error("Unexpected error", e);
        return ProblemResponses.entity(ProblemResponses.INTERNAL,
                "Unexpected error; quote the traceId when reporting it");
    }

    private static String describe(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }
}
