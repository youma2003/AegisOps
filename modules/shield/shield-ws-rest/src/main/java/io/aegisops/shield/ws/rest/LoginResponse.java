package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.api.AuthToken;

import java.time.Instant;
import java.util.List;

/**
 * Answer of a successful login: {@code {"token":"eyJ...","tokenType":"Bearer","expiresAt":"...","roles":["ADMIN"]}}.
 * The client sends the token back as {@code Authorization: Bearer <token>}.
 */
public record LoginResponse(String token, String tokenType, Instant expiresAt, List<Role> roles) {

    static LoginResponse of(AuthToken token) {
        return new LoginResponse(token.token(), "Bearer", token.expiresAt(),
                token.roles().stream().sorted().toList());
    }
}
