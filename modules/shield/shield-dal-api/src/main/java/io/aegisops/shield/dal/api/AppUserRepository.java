package io.aegisops.shield.dal.api;

import io.aegisops.shield.infra.AppUser;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the users who can log in (tables app_user + user_role).
 * Implemented by shield-dal-jpa; used by the login and user services in shield-service-impl.
 * No delete: a user who must not log in any more is disabled ({@code enabled = false}), so the audit trail
 * still points to a real account.
 */
public interface AppUserRepository {

    /**
     * Inserts a new user, or updates it (roles included) if a user with the same id already exists.
     * Returns what was saved. A second user with the same username is refused by the database.
     */
    AppUser save(AppUser user);

    /** The user with this id, or an empty Optional if there is none. */
    Optional<AppUser> findById(UUID id);

    /** The user with this username (unique), or an empty Optional: used by login. */
    Optional<AppUser> findByUsername(String username);

    /** Every user, sorted by username. */
    List<AppUser> findAll();
}
