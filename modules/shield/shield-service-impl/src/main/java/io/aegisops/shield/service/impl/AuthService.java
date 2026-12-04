package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ErrorType;
import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.service.api.AuthToken;
import io.aegisops.shield.service.impl.crud.AppUserCrudService;
import io.aegisops.shield.service.impl.crud.AuditEntryCrudService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Login: checks the BCrypt hash and issues a JWT. Every attempt, failed or not, writes an audit line.
 * <p>
 * Deliberately <em>not</em> transactional: the LOGIN_FAILED line must stay even though the call then throws.
 */
@Service
public class AuthService {

    /** 401, the same for an unknown user, a wrong password and a disabled account. */
    public static final ErrorType INVALID_CREDENTIALS =
            new ErrorType("invalid-credentials", "Invalid username or password", 401);

    private final AppUserCrudService users;
    private final PasswordEncoder passwords;
    private final JwtTokenIssuer tokens;
    private final AuditEntryCrudService audit;
    /** Checked when the username is unknown, so that case takes as long as a wrong password (no user enumeration). */
    private final String dummyHash;

    public AuthService(AppUserCrudService users, PasswordEncoder passwords, JwtTokenIssuer tokens,
                       AuditEntryCrudService audit) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.audit = audit;
        this.dummyHash = passwords.encode("not-a-real-password");
    }

    /** @throws AegisException {@link #INVALID_CREDENTIALS} whatever was wrong */
    public AuthToken login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            throw invalid();
        }
        Optional<AppUser> found = users.findByUsername(username);
        boolean passwordOk = passwords.matches(password, found.map(AppUser::passwordHash).orElse(dummyHash));
        if (found.isEmpty() || !passwordOk || !found.get().enabled()) {
            audit.record(username, AuditActions.LOGIN_FAILED, username, null);
            throw invalid();
        }
        AppUser user = found.get();
        AuthToken token = tokens.issue(user);
        audit.record(user.username(), AuditActions.LOGIN, user.username(), null);
        return token;
    }

    private static AegisException invalid() {
        return new AegisException(INVALID_CREDENTIALS, "Invalid username or password");
    }
}
