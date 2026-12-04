package io.aegisops.telemetry.ws.rest;

import io.aegisops.core.infra.trace.TraceIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Reuses the caller's {@code X-Trace-Id} (or creates one), puts it in the MDC for the logs, the error bodies and the
 * Kafka events, and echoes it in the response. Runs first.
 *
 * <p>Temporary home: architecture.md puts the TraceIdFilter in core-ws (not created yet); it moves there with it.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = TraceIds.reuseOrCreate(request.getHeader(TraceIds.HTTP_HEADER));
        MDC.put(TraceIds.MDC_KEY, traceId);
        response.setHeader(TraceIds.HTTP_HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(TraceIds.MDC_KEY);
        }
    }
}
