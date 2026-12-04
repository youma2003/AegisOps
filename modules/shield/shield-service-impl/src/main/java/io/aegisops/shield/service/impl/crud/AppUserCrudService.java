package io.aegisops.shield.service.impl.crud;

import io.aegisops.shield.dal.api.AppUserRepository;
import io.aegisops.shield.infra.AppUser;
import org.springframework.stereotype.Service;

import java.util.Optional;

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

    public AppUser save(AppUser user) {
        return repository.save(user);
    }
}
