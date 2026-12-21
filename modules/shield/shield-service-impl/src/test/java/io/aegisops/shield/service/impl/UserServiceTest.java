package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.core.infra.error.ValidationException;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.api.UserView;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserServiceTest {

    private static final String PASSWORD = "a-long-password";

    private final ShieldFixture f = new ShieldFixture();

    @Test
    void createdUser_canLogIn_andIsAuditedWithoutThePassword() {
        UserView sam = f.shield.createUser("sam", PASSWORD, Set.of(Role.SRE), "root");

        assertThat(f.auditRows.last()).satisfies(line -> {
            assertThat(line.action()).isEqualTo(AuditActions.USER_CREATED);
            assertThat(line.actor()).isEqualTo("root");
            assertThat(line.target()).isEqualTo("sam");
            assertThat(line.detailsJson()).contains("SRE").doesNotContain(PASSWORD).doesNotContain("$2");
        });
        assertThat(f.shield.getUser(sam.id())).isEqualTo(sam);
        assertThat(f.shield.listUsers()).containsExactly(sam);
        assertThat(f.shield.login("sam", PASSWORD).roles()).containsExactly(Role.SRE);
    }

    @Test
    void badUsernamesAndPasswords_areRefused() {
        for (String name : new String[]{null, " ", "ab", "with space", "-dash", "x".repeat(65), "system", "AI_COMMANDER"}) {
            assertThatThrownBy(() -> f.shield.createUser(name, PASSWORD, Set.of(Role.SRE), "root"))
                    .as("username %s", name).isInstanceOf(ValidationException.class);
        }
        for (String password : new String[]{null, "", "too-short", "x".repeat(73), "\u00e9".repeat(37)}) {
            assertThatThrownBy(() -> f.shield.createUser("sam", password, Set.of(Role.SRE), "root"))
                    .as("password %s", password).isInstanceOf(ValidationException.class);
        }
        assertThatThrownBy(() -> f.shield.createUser("sam", PASSWORD, Set.of(), "root"))
                .isInstanceOf(ValidationException.class);
        assertThat(f.userRows.rows).isEmpty();
        assertThat(f.auditRows.rows).isEmpty();
    }

    @Test
    void aUsernameIsUsedOnce_whateverTheCase() {
        f.shield.createUser("sam", PASSWORD, Set.of(Role.SRE), "root");

        assertThatThrownBy(() -> f.shield.createUser("Sam", PASSWORD, Set.of(Role.ADMIN), "root"))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.type()).isEqualTo(UserService.USERNAME_TAKEN));
    }

    @Test
    void disabledUser_cannotLogIn_untilEnabledAgain() {
        UserView sam = f.shield.createUser("sam", PASSWORD, Set.of(Role.SRE), "root");

        f.shield.updateUser(sam.id(), false, Set.of(Role.SRE), "root");
        assertThatThrownBy(() -> f.shield.login("sam", PASSWORD)).isInstanceOf(AegisException.class);

        f.shield.updateUser(sam.id(), true, Set.of(Role.VIEWER), "root");
        assertThat(f.shield.login("sam", PASSWORD).roles()).containsExactly(Role.VIEWER);
        assertThat(f.auditRows.actions()).filteredOn(AuditActions.USER_UPDATED::equals).hasSize(2);
    }

    @Test
    void theLastEnabledAdmin_staysAnEnabledAdmin() {
        UserView root = f.shield.createUser("root", PASSWORD, Set.of(Role.ADMIN), "SYSTEM");
        UserView second = f.shield.createUser("second", PASSWORD, Set.of(Role.ADMIN), "root");
        f.shield.updateUser(second.id(), false, Set.of(Role.ADMIN), "root"); // a disabled admin does not count

        assertThatThrownBy(() -> f.shield.updateUser(root.id(), false, Set.of(Role.ADMIN), "root"))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.type()).isEqualTo(UserService.LAST_ADMIN));
        assertThatThrownBy(() -> f.shield.updateUser(root.id(), true, Set.of(Role.SRE), "root"))
                .isInstanceOf(ConflictException.class);

        f.shield.updateUser(second.id(), true, Set.of(Role.ADMIN), "root");
        assertThat(f.shield.updateUser(root.id(), true, Set.of(Role.SRE), "second").roles()).containsExactly(Role.SRE);
    }

    @Test
    void resetPassword_replacesTheOldOne_andKeepsTheRest() {
        UserView sam = f.shield.createUser("sam", PASSWORD, Set.of(Role.SRE), "root");

        f.shield.resetUserPassword(sam.id(), "another-long-one", "root");

        assertThatThrownBy(() -> f.shield.login("sam", PASSWORD)).isInstanceOf(AegisException.class);
        assertThat(f.shield.login("sam", "another-long-one").roles()).containsExactly(Role.SRE);
        assertThat(f.auditRows.actions()).contains(AuditActions.USER_PASSWORD_RESET);
        assertThatThrownBy(() -> f.shield.resetUserPassword(sam.id(), "short", "root"))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void unknownUser_isNotFound() {
        UUID unknown = UUID.randomUUID();
        assertThatThrownBy(() -> f.shield.getUser(unknown)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> f.shield.updateUser(unknown, true, Set.of(Role.SRE), "root"))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> f.shield.resetUserPassword(unknown, PASSWORD, "root"))
                .isInstanceOf(NotFoundException.class);
    }
}
