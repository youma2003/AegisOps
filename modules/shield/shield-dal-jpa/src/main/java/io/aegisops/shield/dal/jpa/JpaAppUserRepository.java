package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.dal.api.AppUserRepository;
import io.aegisops.shield.infra.AppUser;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Implements {@link AppUserRepository} with JPA. Takes and returns {@link AppUser} records only. */
@Repository
public class JpaAppUserRepository implements AppUserRepository {

    private final AppUserJpaRepository jpa;

    public JpaAppUserRepository(AppUserJpaRepository jpa) {
        this.jpa = jpa;
    }

    /** Flushes right away, so a duplicate username fails here, inside save(). */
    @Override
    @Transactional
    public AppUser save(AppUser user) {
        AppUserEntity entity = jpa.findById(user.id())
                .map(existing -> {
                    existing.copyFrom(user);
                    return existing;
                })
                .orElseGet(() -> AppUserEntity.newFrom(user));
        return jpa.saveAndFlush(entity).toRecord();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AppUser> findById(UUID id) {
        return jpa.findById(id).map(AppUserEntity::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AppUser> findByUsername(String username) {
        return jpa.findByUsername(username).map(AppUserEntity::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AppUser> findAll() {
        return jpa.findAllByOrderByUsernameAsc().stream().map(AppUserEntity::toRecord).toList();
    }
}
