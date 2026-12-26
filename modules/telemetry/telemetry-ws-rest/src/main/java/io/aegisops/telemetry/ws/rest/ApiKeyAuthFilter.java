package io.aegisops.telemetry.ws.rest;

import io.aegisops.core.infra.trace.Headers;
import io.aegisops.core.ws.ProblemResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.List;

/**
 * Protects {@link #PROBE_PATHS}, the only paths meant for a machine instead of a person: the request must carry a
 * known {@code X-API-Key}, otherwise 401 problem+json. People use a JWT (core-ws) on every other path.
 *
 * <p>Keys come from {@code aegis.security.api-keys.<name>=<key>}. No key configured = every call is refused
 * (closed by default). Registered on its URL pattern by {@link WsRestConfig}.
 */
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    /** Servlet URL pattern (contracts, section 8: probe heartbeat). */
    static final String PROBE_PATHS = "/api/v1/probe/*";

    private final List<String> keys;
    private final ProblemResponses problems;

    public ApiKeyAuthFilter(Collection<String> keys, ProblemResponses problems) {
        this.keys = keys.stream().filter(key -> !key.isBlank()).toList();
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!known(request.getHeader(Headers.API_KEY))) {
            problems.write(response, ProblemResponses.UNAUTHORIZED, "Missing or unknown " + Headers.API_KEY + " header");
            return;
        }
        chain.doFilter(request, response);
    }

    /** Constant-time comparison, so the response time does not leak how much of a key was right. */
    private boolean known(String presented) {
        if (presented == null) {
            return false;
        }
        byte[] given = presented.getBytes(StandardCharsets.UTF_8);
        boolean found = false;
        for (String key : keys) {
            found |= MessageDigest.isEqual(given, key.getBytes(StandardCharsets.UTF_8));
        }
        return found;
    }
}
