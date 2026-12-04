package io.aegisops.telemetry.dal.jpa;

import io.aegisops.telemetry.dal.ServerRepository;
import io.aegisops.telemetry.infra.Server;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link ServerRepository} backed by PostgreSQL through Spring Data JPA.
 * Converts between {@link ServerEntity} and the domain {@link Server}; nothing JPA leaks out.
 * No transactions here: the boundary belongs to ServerCrudService.      
 */
@Repository
class JpaServerRepository implements ServerRepository {

    private final ServerJpaRepository jpa;

    JpaServerRepository(ServerJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<Server> findAll() {
        return jpa.findAll().stream().map(ServerEntity::toDomain).toList();
    }

    @Override
    public Optional<Server> findById(UUID id) {
        return jpa.findById(id).map(ServerEntity::toDomain);
    }

    @Override
    public Optional<Server> findByKey(String serverKey) {
        return jpa.findByServerKey(serverKey).map(ServerEntity::toDomain);
    }

    @Override
    public boolean existsByKey(String serverKey) {
        return jpa.existsByServerKey(serverKey);
    }

    @Override
    public Server save(Server server) {
        ServerEntity entity = jpa.findById(server.id())
                .map(existing -> {
                    existing.copyFrom(server);
                    return existing;
                })
                .orElseGet(() -> ServerEntity.from(server));
        return jpa.save(entity).toDomain();
    }

    @Override
    public void deleteById(UUID id) {
        jpa.deleteById(id);
    }
}