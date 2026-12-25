package io.aegisops.commander.demo;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * DEMO ONLY, off by default ({@code aegis.demo.local-login=true}). For the offline demo, where shield is simulated and
 * cannot issue tokens: the dashboard's sign-in gets an SRE token signed here, with the same secret and issuer as shield's,
 * for user {@code sre.demo} and the password {@code aegis.demo.local-login-password} (12 characters at least, no default).
 * In the real chain this stays off and shield-app issues every token.
 */
@Component
@ConditionalOnProperty(name = "aegis.demo.local-login", havingValue = "true")
public class DemoTokenIssuer {

    public static final String USER = "sre.demo";
    private static final Logger log = LoggerFactory.getLogger(DemoTokenIssuer.class);

    private final NimbusJwtEncoder encoder;
    private final String issuer;
    private final byte[] password;

    DemoTokenIssuer(@Value("${aegisops.security.jwt.secret}") String secret,
                    @Value("${aegisops.security.jwt.issuer:aegisops}") String issuer,
                    @Value("${aegis.demo.local-login-password:}") String password) {
        if (password.length() < 12) {
            throw new IllegalStateException("aegis.demo.local-login=true needs aegis.demo.local-login-password (12+ characters)");
        }
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(
                new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
        this.issuer = issuer;
        this.password = password.getBytes(StandardCharsets.UTF_8);
        log.warn("DEMO MODE: local sign-in for '{}' is ON (aegis.demo.local-login=true)", USER);
    }

    /** A 1-hour SRE token for {@link #USER} with the right password; empty otherwise. */
    public Optional<String> issue(String username, String candidate) {
        boolean ok = USER.equals(username) && candidate != null
                && MessageDigest.isEqual(password, candidate.getBytes(StandardCharsets.UTF_8));   // constant time
        if (!ok) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).subject(USER).issuedAt(now)
                .expiresAt(now.plus(1, ChronoUnit.HOURS)).claim("roles", List.of("SRE")).build();
        return Optional.of(encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue());
    }
}
