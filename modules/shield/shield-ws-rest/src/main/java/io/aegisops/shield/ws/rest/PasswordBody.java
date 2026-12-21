package io.aegisops.shield.ws.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code PUT /api/v1/users/{id}/password}. The password is never logged or echoed back. */
public record PasswordBody(@NotBlank @Size(max = 256) String password) {

    @Override
    public String toString() {
        return "PasswordBody[]";
    }
}
