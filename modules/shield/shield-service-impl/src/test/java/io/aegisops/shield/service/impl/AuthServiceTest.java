package io.aegisops.shield.service.impl;

import io.aegisops.core.infra.error.AegisException;
import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import io.aegisops.shield.service.api.AuthToken;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthServiceTest {

    private final ShieldFixture f = new ShieldFixture();

    @Test
    void login_issuesAJwtTheDecoderAccepts() {
        AppUser alice = user("alice", "s3cret!", true, Role.ADMIN, Role.SRE);

        AuthToken token = f.shield.login("alice", "s3cret!");

        assertThat(token.roles()).containsExactlyInAnyOrder(Role.ADMIN, Role.SRE);
        assertThat(token.expiresAt()).isEqualTo(ShieldFixture.T0.plus(Duration.ofHours(1)));

        // What core-ws will do: check the signature with the same secret, then read the claims.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(
                new SecretKeySpec(ShieldFixture.SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256")).build();
        decoder.setJwtValidator(jwt -> org.springframework.security.oauth2.core.OAuth2TokenValidatorResult.success());
        Jwt jwt = decoder.decode(token.token());
        assertThat(jwt.getSubject()).isEqualTo("alice");
        assertThat(jwt.getClaimAsString(JwtTokenIssuer.CLAIM_USER_ID)).isEqualTo(alice.id().toString());
        assertThat(jwt.getClaimAsStringList(JwtTokenIssuer.CLAIM_ROLES)).containsExactly("ADMIN", "SRE");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("aegisops");

        assertThat(f.auditRows.actions()).containsExactly(AuditActions.LOGIN);
        assertThat(f.auditRows.last().actor()).isEqualTo("alice");
    }

    @Test
    void wrongPassword_unknownUser_disabledUser_allGiveTheSame401() {
        user("alice", "s3cret!", true, Role.ADMIN);
        user("ghost", "s3cret!", false, Role.VIEWER);

        for (String[] attempt : new String[][]{{"alice", "wrong"}, {"nobody", "s3cret!"}, {"ghost", "s3cret!"}}) {
            assertThatThrownBy(() -> f.shield.login(attempt[0], attempt[1]))
                    .isInstanceOfSatisfying(AegisException.class, e -> {
                        assertThat(e.type()).isEqualTo(AuthService.INVALID_CREDENTIALS);
                        assertThat(e.type().httpStatus()).isEqualTo(401);
                        assertThat(e.getMessage()).isEqualTo("Invalid username or password");
                    });
        }
        assertThat(f.auditRows.actions()).containsOnly(AuditActions.LOGIN_FAILED).hasSize(3);
    }

    @Test
    void blankCredentials_areRejectedWithoutAuditNoise() {
        assertThatThrownBy(() -> f.shield.login(" ", "x")).isInstanceOf(AegisException.class);
        assertThatThrownBy(() -> f.shield.login("alice", "")).isInstanceOf(AegisException.class);
        assertThatThrownBy(() -> f.shield.login(null, null)).isInstanceOf(AegisException.class);
        assertThat(f.auditRows.rows).isEmpty();
    }

    @Test
    void aVeryLongUsername_stillFitsTheAuditColumn() {
        String longName = "x".repeat(300);

        assertThatThrownBy(() -> f.shield.login(longName, "pw")).isInstanceOf(AegisException.class);

        assertThat(f.auditRows.last().actor()).hasSize(64);
        assertThat(f.auditRows.last().target()).hasSize(255);
    }

    @Test
    void jwtProperties_refuseAShortSecret() {
        assertThatThrownBy(() -> new JwtProperties("too-short", Duration.ofHours(1), "aegisops"))
                .isInstanceOf(io.aegisops.core.infra.error.ValidationException.class);
    }

    private AppUser user(String username, String password, boolean enabled, Role... roles) {
        AppUser user = new AppUser(UUID.randomUUID(), username, f.passwords.encode(password), enabled, Set.of(roles));
        f.userRows.save(user);
        return user;
    }
}
