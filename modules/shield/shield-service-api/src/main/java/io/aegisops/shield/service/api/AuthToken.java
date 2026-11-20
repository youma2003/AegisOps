package io.aegisops.shield.service.api;

import io.aegisops.core.infra.Checks;
import io.aegisops.shield.infra.Role;

import java.time.Instant;
import java.util.Set;

/**
 * The answer to a successful login.
 *
 * @param token     the JWT, sent back by the client as {@code Authorization: Bearer <token>}
 * @param expiresAt when the token stops being accepted
 * @param roles     what the user is allowed to do (also written inside the token)
 */
public record AuthToken(String token, Instant expiresAt, Set<Role> roles) {

    public AuthToken {
        Checks.notBlank(token, "token");
        Checks.notNull(expiresAt, "expiresAt");
        roles = Set.copyOf(roles);
    }
}
