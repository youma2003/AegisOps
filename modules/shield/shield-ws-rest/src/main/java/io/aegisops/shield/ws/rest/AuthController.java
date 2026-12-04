package io.aegisops.shield.ws.rest;

import io.aegisops.shield.service.api.ShieldModule;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /api/v1/auth/login}, public (listed in {@code aegisops.security.public-paths}).
 * A wrong username, a wrong password and a disabled account all give the same 401 {@code invalid-credentials}.
 * Attempts per client IP are limited by {@link LoginRateLimitFilter}.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final ShieldModule shield;

    public AuthController(ShieldModule shield) {
        this.shield = shield;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest body) {
        return LoginResponse.of(shield.login(body.username(), body.password()));
    }
}
