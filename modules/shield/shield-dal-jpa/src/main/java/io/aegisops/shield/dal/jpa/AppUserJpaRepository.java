package io.aegisops.shield.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data access to table app_user. Only {@link JpaAppUserRepository} uses it. */
public interface AppUserJpaRepository extends JpaRepository<AppUserEntity, UUID> {

    /** SELECT ... WHERE username = ? (unique) */
    Optional<AppUserEntity> findByUsername(String username);

    /** SELECT ... ORDER BY username */
    List<AppUserEntity> findAllByOrderByUsernameAsc();
}
