package io.aegisops.shield.ws.rest;

import io.aegisops.core.ws.ProblemResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The contract's RateLimitFilter: slows down password guessing on {@code POST /api/v1/auth/login}.
 * Each client IP gets {@link LoginRateLimitProperties#maxAttempts()} attempts per fixed window; one more gives
 * 429 {@code too-many-requests} (problem+json) with {@code Retry-After}, without reaching the login service.
 * <p>
 * Counters live in memory, per instance: enough for one shield-app. The client IP is the TCP peer
 * ({@code getRemoteAddr}); behind Nginx, enable {@code server.forward-headers-strategy} so it is the real client.
 */
public class LoginRateLimitFilter extends OncePerRequestFilter {

    static final String LOGIN_PATH = "/api/v1/auth/login";
    /** Above this many tracked IPs, counters of past windows are dropped. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final LoginRateLimitProperties properties;
    private final ProblemResponses problems;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public LoginRateLimitFilter(LoginRateLimitProperties properties, ProblemResponses problems, Clock clock) {
        this.properties = properties;
        this.problems = problems;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !("POST".equals(request.getMethod()) && LOGIN_PATH.equals(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long windowMillis = properties.window().toMillis();
        long now = clock.millis();
        long current = now / windowMillis;
        Window w = windows.compute(request.getRemoteAddr(),
                (ip, old) -> old == null || old.index != current ? new Window(current, 1) : old.plusOne());
        if (w.count > properties.maxAttempts()) {
            long retryAfterSeconds = Math.max(1, ((current + 1) * windowMillis - now + 999) / 1000);
            response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
            problems.write(response, ProblemResponses.TOO_MANY_REQUESTS,
                    "Too many login attempts; try again in " + retryAfterSeconds + " s");
            return;
        }
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(old -> old.index != current);
        }
        chain.doFilter(request, response);
    }

    private record Window(long index, int count) {
        Window plusOne() {
            return new Window(index, count + 1);
        }
    }
}
