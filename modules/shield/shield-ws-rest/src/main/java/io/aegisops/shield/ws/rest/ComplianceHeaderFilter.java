package io.aegisops.shield.ws.rest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * The contract's ComplianceHeaderFilter: shield answers with security data (tokens, the blocklist, the audit
 * trail), so no copy of an API answer may be kept by a browser, a proxy or another site. Added to every
 * {@code /api/*} response, on top of the headers Spring Security already sets
 * ({@code X-Content-Type-Options: nosniff}, {@code X-Frame-Options: DENY}):
 * <ul>
 *   <li>{@code Cache-Control: no-store} and {@code Pragma: no-cache}: never cached, errors included;</li>
 *   <li>{@code Content-Security-Policy: default-src 'none'; frame-ancestors 'none'}: a JSON answer can never run
 *       or load anything, nor be framed;</li>
 *   <li>{@code Referrer-Policy: no-referrer}: no shield URL leaks to another site.</li>
 * </ul>
 * Set before the request goes on, so 401, 403 and 429 answers carry them too.
 */
public class ComplianceHeaderFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
        response.setHeader("Referrer-Policy", "no-referrer");
        chain.doFilter(request, response);
    }
}
