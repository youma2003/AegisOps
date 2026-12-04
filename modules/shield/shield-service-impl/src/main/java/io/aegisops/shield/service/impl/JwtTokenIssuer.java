package io.aegisops.shield.service.impl;

import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.api.AuthToken;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

/**
 * Issues the login JWT (HS256). Claims: {@code sub} = username, {@code uid} = user id, {@code roles} = role names
 * (e.g. {@code ["ADMIN"]}), {@code iss}, {@code iat}, {@code exp}.
 */
@Component
public class JwtTokenIssuer {

    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_USER_ID = "uid";

    private final JwtEncoder encoder;
    private final JwtProperties properties;
    private final Clock clock;

    public JwtTokenIssuer(JwtEncoder encoder, JwtProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    public AuthToken issue(AppUser user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.ttl());
        Set<Role> roles = user.roles();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(user.username())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(CLAIM_USER_ID, user.id().toString())
                .claim(CLAIM_ROLES, roles.stream().map(Role::name).sorted().toList())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AuthToken(token, expiresAt, roles);
    }
}
