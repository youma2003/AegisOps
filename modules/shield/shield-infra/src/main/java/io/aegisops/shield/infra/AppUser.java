package io.aegisops.shield.infra;

import io.aegisops.core.infra.Checks;

import java.util.Set;
import java.util.UUID;

/**
 * A user who can log in (tables app_user + user_role).
 *
 * @param passwordHash BCrypt hash, never the password; hidden in {@link #toString()}
 */
public record AppUser(UUID id, String username, String passwordHash, boolean enabled, Set<Role> roles) {

    public AppUser {
        Checks.notNull(id, "id");
        Checks.notBlank(username, "username");
        Checks.notBlank(passwordHash, "passwordHash");
        Checks.isTrue(passwordHash.startsWith("$2"), "passwordHash must be a BCrypt hash");
        roles = Checks.setOf(roles, "roles");
        Checks.isTrue(!roles.isEmpty(), "a user needs at least one role");
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    /** Never print the hash in logs. */
    @Override
    public String toString() {
        return "AppUser[id=" + id + ", username=" + username + ", enabled=" + enabled + ", roles=" + roles + "]";
    }
}
