package io.aegisops.telemetry.dal.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data access to table {@code server}. Internal to this module: only
 * {@link JpaServerRepository} uses it.
 */
interface ServerJpaRepository extends JpaRepository<ServerEntity, UUID> {

    Optional<ServerEntity> findByServerKey(String serverKey);

    boolean existsByServerKey(String serverKey);
}