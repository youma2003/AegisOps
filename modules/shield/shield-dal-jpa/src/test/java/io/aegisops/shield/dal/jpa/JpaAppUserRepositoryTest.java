package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JpaAppUserRepository against PostgreSQL (tables app_user + user_role). */
class JpaAppUserRepositoryTest extends PostgresJpaTest {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuJ3Y9yW8i0kG6bq2zZ1tYp4vXQeHn7Ka";

    @Autowired
    JpaAppUserRepository repository;

    @Test
    void saveThenFindByUsername_returnsSameUser_withRoles() {
        AppUser alice = user("alice", Role.ADMIN, Role.SRE);

        repository.save(alice);
        flushAndClear();

        assertThat(repository.findByUsername("alice")).contains(alice);
        assertThat(repository.findById(alice.id())).contains(alice);
        assertThat(repository.findByUsername("nobody")).isEmpty();
    }

    @Test
    void saveAgain_replacesRoles_andDisables() {
        AppUser bob = user("bob", Role.ADMIN, Role.SRE);
        repository.save(bob);
        flushAndClear();

        AppUser demoted = new AppUser(bob.id(), "bob", HASH, false, Set.of(Role.VIEWER));
        repository.save(demoted);
        flushAndClear();

        assertThat(repository.findById(bob.id())).contains(demoted);
        assertThat(column("app_user", bob.id(), "version", Long.class)).isEqualTo(1L);
    }

    @Test
    void sameUsernameTwice_isRejectedByTheDatabase() {
        repository.save(user("carol", Role.VIEWER));

        assertThatThrownBy(() -> repository.save(user("carol", Role.SRE)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findAll_sortedByUsername() {
        AppUser zoe = user("zoe", Role.VIEWER);
        AppUser adam = user("adam", Role.ADMIN);
        repository.save(zoe);
        repository.save(adam);
        flushAndClear();

        assertThat(repository.findAll()).containsExactly(adam, zoe);
    }

    private static AppUser user(String username, Role... roles) {
        return new AppUser(UUID.randomUUID(), username, HASH, true, Set.of(roles));
    }
}
