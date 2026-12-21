package io.aegisops.shield.service.api;

import io.aegisops.core.infra.Checks;
import io.aegisops.shield.infra.Role;

import java.util.Set;
import java.util.UUID;

/** A user as seen from outside shield: never the password hash. */
public record UserView(UUID id, String username, boolean enabled, Set<Role> roles) {

    public UserView {
        Checks.notNull(id, "id");
        Checks.notBlank(username, "username");
        roles = Checks.setOf(roles, "roles");
    }
}
