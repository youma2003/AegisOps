package io.aegisops.shield.service.impl.crud;

import io.aegisops.core.infra.error.NotFoundException;
import io.aegisops.shield.dal.api.AppUserRepository;
import io.aegisops.shield.infra.AppUser;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The only owner of {@link AppUserRepository}. */
@Service
public class AppUserCrudService {

    private final AppUserRepository repository;

    public AppUserCrudService(AppUserRepository repository) {
        this.repository = repository;
    }

    /** Empty when unknown: login must not say whether the username or the password was wrong. */
    public Optional<AppUser> findByUsername(String username) {
        return repository.findByUsername(username);
    }

    /** @throws NotFoundException if there is no such user */
    public AppUser get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("User", id));
    }

    /** Every user, sorted by username. */
    public List<AppUser> findAll() {
        return repository.findAll();
    }

    /** {@code true} before the first user exists (the first-admin bootstrap only runs then). */
    public boolean noUsers() {
        return repository.findAll().isEmpty();
    }

    public AppUser save(AppUser user) {
        return repository.save(user);
    }
}
