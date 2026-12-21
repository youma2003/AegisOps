package io.aegisops.shield.ws.rest;

import io.aegisops.shield.infra.Role;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

/** Body of {@code PUT /api/v1/users/{id}}: {@code {"enabled":true,"roles":["SRE"]}}. Both are required. */
public record UpdateUserBody(@NotNull Boolean enabled, @NotEmpty Set<@NotNull Role> roles) {
}
