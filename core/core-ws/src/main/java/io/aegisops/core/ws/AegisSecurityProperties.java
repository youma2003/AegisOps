package io.aegisops.core.ws;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * {@code aegisops.security.*}, read by every app that uses core-ws.
 * <pre>
 * aegisops.security.jwt.secret=${AEGIS_JWT_SECRET}      # same secret in the 3 apps; shield signs, all check
 * aegisops.security.jwt.issuer=aegisops                 # the token's iss claim must equal this
 * aegisops.security.public-paths=/api/v1/auth/login     # reachable without a token (comma separated)
 * </pre>
 * Health, info, the error page and the OpenAPI pages are always public.
 *
 * @param jwt         how tokens are checked
 * @param publicPaths extra paths (Spring path patterns, e.g. {@code /api/v1/probe/**}) open without a token
 */
@ConfigurationProperties("aegisops.security")
public record AegisSecurityProperties(@DefaultValue Jwt jwt, @DefaultValue List<String> publicPaths) {

    /** Paths open in every app. */
    public static final List<String> ALWAYS_PUBLIC = List.of(
            "/error", "/actuator/health", "/actuator/health/**", "/actuator/info",
            "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**");

    public AegisSecurityProperties {
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
    }

    /** {@link #ALWAYS_PUBLIC} plus this app's {@link #publicPaths}. */
    public List<String> allPublicPaths() {
        return java.util.stream.Stream.concat(ALWAYS_PUBLIC.stream(), publicPaths.stream()).distinct().toList();
    }

    /**
     * @param secret at least 32 bytes (HS256); required, the app does not start without it
     * @param issuer expected {@code iss} claim
     */
    public record Jwt(String secret, @DefaultValue("aegisops") String issuer) {

        public Jwt {
            if (secret == null || secret.isBlank()) {
                throw new IllegalArgumentException(
                        "aegisops.security.jwt.secret is required (set AEGIS_JWT_SECRET in the environment)");
            }
            if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalArgumentException("aegisops.security.jwt.secret must be at least 32 bytes");
            }
            if (issuer == null || issuer.isBlank()) {
                throw new IllegalArgumentException("aegisops.security.jwt.issuer must not be blank");
            }
        }
    }
}
