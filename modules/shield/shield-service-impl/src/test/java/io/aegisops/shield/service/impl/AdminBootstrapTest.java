package io.aegisops.shield.service.impl;

import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.api.AuthToken;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminBootstrapTest {

    private final ShieldFixture f = new ShieldFixture();
    private final AdminBootstrap bootstrap = new AdminBootstrap(f.userCrud, f.passwords, f.audit);

    @Test
    void emptyDatabase_createsAnAdminWhoCanLogIn() {
        Optional<AppUser> created = bootstrap.createFirstAdminIfNone("admin", "a-long-enough-password");

        assertThat(created).isPresent();
        assertThat(created.get().roles()).containsExactly(Role.ADMIN);
        assertThat(created.get().passwordHash()).doesNotContain("a-long-enough-password");
        assertThat(f.auditRows.last().action()).isEqualTo(AuditActions.USER_CREATED);
        assertThat(f.auditRows.last().actor()).isEqualTo(AuditActions.SYSTEM);

        AuthToken token = f.shield.login("admin", "a-long-enough-password");
        assertThat(token.roles()).containsExactly(Role.ADMIN);
    }

    @Test
    void usersAlreadyExist_doesNothing() {
        f.userRows.save(new AppUser(UUID.randomUUID(), "alice", f.passwords.encode("x"), true, Set.of(Role.VIEWER)));

        assertThat(bootstrap.createFirstAdminIfNone("admin", "a-long-enough-password")).isEmpty();
        assertThat(f.userRows.findByUsername("admin")).isEmpty();
        assertThat(f.auditRows.actions()).isEmpty();
    }

    @Test
    void noPassword_doesNothing() {
        assertThat(bootstrap.createFirstAdminIfNone("admin", "")).isEmpty();
        assertThat(bootstrap.createFirstAdminIfNone("admin", null)).isEmpty();
        assertThat(f.userRows.findAll()).isEmpty();
    }

    @Test
    void shortPassword_isRefused() {
        assertThatThrownBy(() -> bootstrap.createFirstAdminIfNone("admin", "short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 12");
        assertThat(f.userRows.findAll()).isEmpty();
    }

    @Test
    void blankUsername_defaultsToAdmin() {
        assertThat(bootstrap.createFirstAdminIfNone(" ", "a-long-enough-password").orElseThrow().username())
                .isEqualTo("admin");
    }
}
