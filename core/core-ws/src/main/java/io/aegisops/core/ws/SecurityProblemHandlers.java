package io.aegisops.core.ws;

import io.aegisops.core.infra.error.ErrorType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

/**
 * The security filter's two refusals, written as problem+json like every other error:
 * 401 when there is no valid token, 403 when the token's roles are not enough.
 */
public class SecurityProblemHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    static final String UNAUTHORIZED_DETAIL = "Send a valid token: Authorization: Bearer <JWT>";
    static final String INVALID_TOKEN_DETAIL = "The token is invalid or has expired; log in again";
    static final String FORBIDDEN_DETAIL = "Your role does not allow this action";

    private final ProblemResponses problems;

    public SecurityProblemHandlers(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        boolean tokenSent = request.getHeader("Authorization") != null;
        response.setHeader("WWW-Authenticate", tokenSent ? "Bearer error=\"invalid_token\"" : "Bearer");
        problems.write(response, ProblemResponses.UNAUTHORIZED, tokenSent ? INVALID_TOKEN_DETAIL : UNAUTHORIZED_DETAIL);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
            throws IOException {
        problems.write(response, ErrorType.FORBIDDEN, FORBIDDEN_DETAIL);
    }
}
