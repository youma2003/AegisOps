package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.api.UserView;
import io.aegisops.shield.service.impl.crud.AppUserCrudService;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * User accounts, managed by an ADMIN. Every change writes an audit line in the same transaction; a password is
 * never logged, audited or returned.
 * <ul>
 *   <li>No delete: an account is disabled, so the audit trail still points to a real user.</li>
 *   <li>The last enabled ADMIN cannot be disabled or lose the role: nobody could manage shield any more.</li>
 *   <li>Tokens are stateless: a disabled or changed user keeps the rights of a token already issued until it
 *       expires ({@code aegisops.security.jwt.ttl}); a new login is refused at once.</li>
 * </ul>
 */
@Service
public class UserService {

    public static final ErrorType USERNAME_TAKEN = new ErrorType("username-taken", "Username already used", 409);
    public static final ErrorType LAST_ADMIN = new ErrorType("last-admin", "The last admin must stay", 409);

    /** BCrypt only uses the first 72 bytes of a password. */
    static final int MAX_PASSWORD_BYTES = 72;

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{2,63}");
    /** Actors of the audit trail that are not people: nobody may sign as one of them. */
    private static final Set<String> RESERVED = Set.of(AuditActions.SYSTEM, AuditActions.AI_COMMANDER);

    private final AppUserCrudService users;
    private final PasswordEncoder passwords;
    private final AuditEntryCrudService audit;

    public UserService(AppUserCrudService users, PasswordEncoder passwords, AuditEntryCrudService audit) {
        this.users = users;
        this.passwords = passwords;
        this.audit = audit;
    }

    public List<UserView> list() {
        return users.findAll().stream().map(UserService::view).toList();
    }

    /** @throws io.aegisops.core.infra.error.NotFoundException if there is no such user */
    public UserView get(UUID id) {
        return view(users.get(id));
    }

    /** @throws ConflictException {@link #USERNAME_TAKEN}, also when only upper/lower case differs */
    @Transactional
    public UserView create(String username, String password, Set<Role> roles, String actor) {
        Checks.notBlank(username, "username");
        Checks.isTrue(USERNAME.matcher(username).matches(), "username must be 3 to 64 letters, digits, '.', '_' or "
                + "'-', starting with a letter or a digit");
        Checks.isTrue(RESERVED.stream().noneMatch(username::equalsIgnoreCase), "username " + username + " is reserved");
        checkPassword(password);
        if (users.findAll().stream().anyMatch(u -> u.username().equalsIgnoreCase(username))) {
            throw taken(username);
        }
        AppUser user = new AppUser(UUID.randomUUID(), username, passwords.encode(password), true, roles);
        AppUser saved;
        try {
            saved = users.save(user);
        } catch (DataIntegrityViolationException sameNameAtTheSameTime) {
            throw taken(username);
        }
        audit.record(actor, AuditActions.USER_CREATED, saved.username(), details(saved));
        return view(saved);
    }

    /** Replaces the roles and the enabled flag. */
    @Transactional
    public UserView update(UUID id, boolean enabled, Set<Role> roles, String actor) {
        AppUser before = users.get(id);
        AppUser after = new AppUser(id, before.username(), before.passwordHash(), enabled, roles);
        if (isActiveAdmin(before) && !isActiveAdmin(after)
                && users.findAll().stream().noneMatch(u -> !u.id().equals(id) && isActiveAdmin(u))) {
            throw new ConflictException(LAST_ADMIN, before.username() + " is the only enabled ADMIN");
        }
        AppUser saved = users.save(after);
        audit.record(actor, AuditActions.USER_UPDATED, saved.username(), details(saved));
        return view(saved);
    }

    @Transactional
    public void resetPassword(UUID id, String newPassword, String actor) {
        AppUser user = users.get(id);
        checkPassword(newPassword);
        users.save(new AppUser(id, user.username(), passwords.encode(newPassword), user.enabled(), user.roles()));
        audit.record(actor, AuditActions.USER_PASSWORD_RESET, user.username(), null);
    }

    private static void checkPassword(String password) {
        Checks.notBlank(password, "password");
        Checks.isTrue(password.length() >= AdminBootstrap.MIN_PASSWORD_LENGTH,
                "password must be at least " + AdminBootstrap.MIN_PASSWORD_LENGTH + " characters");
        Checks.isTrue(password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES,
                "password must be at most " + MAX_PASSWORD_BYTES + " bytes");
    }

    private static boolean isActiveAdmin(AppUser user) {
        return user.enabled() && user.hasRole(Role.ADMIN);
    }

    private static ConflictException taken(String username) {
        return new ConflictException(USERNAME_TAKEN, "Username " + username + " is already used");
    }

    private static String details(AppUser user) {
        String roles = user.roles().stream().map(Role::name).sorted().collect(Collectors.joining(","));
        return AuditDetails.with("roles", roles).and("enabled", user.enabled()).json();
    }

    private static UserView view(AppUser user) {
        return new UserView(user.id(), user.username(), user.enabled(), user.roles());
    }
}
