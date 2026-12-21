package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Body of {@code POST /api/v1/users}: {@code {"username":"sam","password":"12+ characters","roles":["SRE"]}}.
 * The service checks the rest (allowed characters, password length). The password is never logged or echoed back.
 */
public record CreateUserBody(
        @NotBlank @Size(max = 64) String username,
        @NotBlank @Size(max = 256) String password,
        @NotEmpty Set<@NotNull Role> roles) {

    @Override
    public String toString() {
        return "CreateUserBody[username=" + username + ", roles=" + roles + "]";
    }
}
