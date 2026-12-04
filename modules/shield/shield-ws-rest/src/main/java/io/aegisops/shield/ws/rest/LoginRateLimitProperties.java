package io.aegisops.shield.ws.rest;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code aegisops.shield.rate-limit.login.*}: how many login attempts one client IP may make per window.
 *
 * @param maxAttempts attempts allowed per window (10 by default)
 * @param window      length of the window (1 minute by default)
 */
@ConfigurationProperties("aegisops.shield.rate-limit.login")
public record LoginRateLimitProperties(@DefaultValue("10") int maxAttempts, @DefaultValue("1m") Duration window) {

    public LoginRateLimitProperties {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("aegisops.shield.rate-limit.login.max-attempts must be at least 1");
        }
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("aegisops.shield.rate-limit.login.window must be positive");
        }
    }
}
