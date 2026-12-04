package io.aegisops.telemetry.ws.rest;

import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.core.infra.error.Problem;
import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.infra.trace.TraceIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * Protects /api/**: the request must carry a known {@code X-API-Key}. The key's name becomes the caller
 * (request attribute {@link #CALLER}), used e.g. as {@code startedBy} of a chaos run. Anything else: 401 problem+json.
 *
 * <p>Keys come from {@code aegis.security.api-keys.<name>=<key>}. No key configured = every /api call is refused
 * (closed by default). Humans will log in with JWT once core-ws provides it; this filter stays for machines.
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String CALLER = "aegis.caller";
    static final ErrorType UNAUTHORIZED = new ErrorType("unauthorized", "Unauthorized", 401);

    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthFilter.class);

    private final Map<String, String> keysByName;
    private final JsonMapper json = JsonMapper.builder().build();

    public ApiKeyAuthFilter(Map<String, String> keysByName) {
        this.keysByName = Map.copyOf(keysByName);
        if (this.keysByName.isEmpty()) {
            log.warn("No aegis.security.api-keys configured: every /api request will get 401");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String caller = callerOf(request.getHeader(Headers.API_KEY));
        if (caller == null) {
            String traceId = TraceIds.reuseOrCreate(MDC.get(TraceIds.MDC_KEY));
            Problem problem = Problem.of(UNAUTHORIZED, "Missing or unknown " + Headers.API_KEY + " header", traceId);
            response.setStatus(UNAUTHORIZED.httpStatus());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getOutputStream().write(json.writeValueAsString(problem).getBytes(StandardCharsets.UTF_8));
            return;
        }
        request.setAttribute(CALLER, caller);
        chain.doFilter(request, response);
    }

    /** Constant-time comparison, so the response time does not leak how much of a key was right. */
    private String callerOf(String presented) {
        if (presented == null || presented.isBlank()) {
            return null;
        }
        byte[] given = presented.getBytes(StandardCharsets.UTF_8);
        String found = null;
        for (Map.Entry<String, String> e : keysByName.entrySet()) {
            if (MessageDigest.isEqual(given, e.getValue().getBytes(StandardCharsets.UTF_8))) {
                found = e.getKey();
            }
        }
        return found;
    }
}
