package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.Checks;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * {@code aegisops.security.jwt.*}: how login tokens are signed (HS256). The secret comes from the environment
 * ({@code .env}, never Git) and must be the same in every app that checks the tokens (core-ws).
 *
 * @param secret at least 32 bytes (256 bits), as HS256 requires
 * @param ttl    how long a token is accepted, 1 hour by default
 * @param issuer the {@code iss} claim
 */
@ConfigurationProperties("aegisops.security.jwt")
public record JwtProperties(
        String secret,
        @DefaultValue("1h") Duration ttl,
        @DefaultValue("aegisops") String issuer) {

    public JwtProperties {
        Checks.notBlank(secret, "aegisops.security.jwt.secret");
        Checks.isTrue(secret.getBytes(StandardCharsets.UTF_8).length >= 32,
                "aegisops.security.jwt.secret must be at least 32 bytes");
        Checks.isTrue(ttl != null && !ttl.isNegative() && !ttl.isZero(), "aegisops.security.jwt.ttl must be positive");
        Checks.notBlank(issuer, "aegisops.security.jwt.issuer");
    }
}
