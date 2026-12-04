package io.aegisops.core.ws;

import io.aegisops.core.infra.trace.TraceIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * First filter of every request: reuses the incoming {@code X-Trace-Id} when it is valid, otherwise creates one,
 * puts it in the logs (MDC {@code traceId}) and sends it back in the response header.
 * Services read it from the MDC to put it in audit lines, Kafka events and gRPC metadata.
 */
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
