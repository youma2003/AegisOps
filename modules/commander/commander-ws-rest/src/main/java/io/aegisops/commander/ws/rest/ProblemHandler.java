package io.aegisops.commander.ws.rest;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.Problem;
import io.aegisops.core.infra.trace.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Every error of the commander API as {@code application/problem+json} (core-infra {@link Problem}) with a trace id:
 * the incoming X-Trace-Id when valid, otherwise a new one. To be replaced by the shared core-ws (M2) when it lands.
 */
@RestControllerAdvice(basePackageClasses = ProblemHandler.class)
class ProblemHandler {

    static final MediaType PROBLEM_JSON = MediaType.parseMediaType("application/problem+json");

    /** 400 / 404 / 409 thrown by the services. */
    @ExceptionHandler(AegisException.class)
    ResponseEntity<Problem> business(AegisException e, HttpServletRequest request) {
        return respond(Problem.of(e, traceId(request)));
    }

    /** A malformed id (not a UUID), an unknown status, an unreadable JSON body: 400. */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    ResponseEntity<Problem> badRequest(Exception e, HttpServletRequest request) {
        String detail = e instanceof MethodArgumentTypeMismatchException mismatch
                ? "Invalid value '" + mismatch.getValue() + "' for " + mismatch.getName()
                : "Unreadable request body";
        return respond(Problem.of(ErrorType.VALIDATION, detail, traceId(request)));
    }

    private static ResponseEntity<Problem> respond(Problem problem) {
        return ResponseEntity.status(problem.status())
                .contentType(PROBLEM_JSON)
                .header(TraceIds.HTTP_HEADER, problem.traceId())
                .body(problem);
    }

    private static String traceId(HttpServletRequest request) {
        return TraceIds.reuseOrCreate(request.getHeader(TraceIds.HTTP_HEADER));
    }
}
