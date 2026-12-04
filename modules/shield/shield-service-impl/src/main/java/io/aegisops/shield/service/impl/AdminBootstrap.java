package io.aegisops.shield.service.impl;

import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.impl.crud.AppUserCrudService;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Creates the very first user, so somebody can log in on a fresh database.
 * Runs at startup (shield-app) with {@code AEGIS_ADMIN_USERNAME} / {@code AEGIS_ADMIN_PASSWORD} from {@code .env}.
 * It does something only while {@code app_user} is empty: once any user exists, the password in {@code .env}
 * is ignored, so changing it later never resets an account.
 */
@Service
public class AdminBootstrap {

    /** A short first password would be the weakest point of the whole platform. */
    public static final int MIN_PASSWORD_LENGTH = 12;

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AppUserCrudService users;
    private final PasswordEncoder passwords;
    private final AuditEntryCrudService audit;

    public AdminBootstrap(AppUserCrudService users, PasswordEncoder passwords, AuditEntryCrudService audit) {
        this.users = users;
        this.passwords = passwords;
        this.audit = audit;
    }

    /**
     * @param password blank = do nothing (a warning is logged if there is still no user)
     * @return the admin created, or empty if users already existed or no password was given
     * @throws IllegalArgumentException if a password is given but shorter than {@link #MIN_PASSWORD_LENGTH}
     */
    @Transactional
    public Optional<AppUser> createFirstAdminIfNone(String username, String password) {
        if (!users.noUsers()) {
            return Optional.empty();
        }
        if (password == null || password.isBlank()) {
            log.warn("No user exists yet and AEGIS_ADMIN_PASSWORD is not set: nobody can log in to shield");
            return Optional.empty();
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "AEGIS_ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        String name = (username == null || username.isBlank()) ? "admin" : username.strip();
        AppUser admin = users.save(new AppUser(UUID.randomUUID(), name, passwords.encode(password), true,
                Set.of(Role.ADMIN)));
        audit.record(AuditActions.SYSTEM, AuditActions.USER_CREATED, name,
                AuditDetails.with("roles", "ADMIN").and("reason", "first admin, created at startup").json());
        log.info("Created the first admin user '{}'", name);
        return Optional.of(admin);
    }
}
