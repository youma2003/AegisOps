package io.aegisops.shield.app;

import io.aegisops.shield.service.impl.AdminBootstrap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * At startup, before the app reports ready: creates the first ADMIN from {@code AEGIS_ADMIN_USERNAME} /
 * {@code AEGIS_ADMIN_PASSWORD} if no user exists yet. A password shorter than 12 characters stops the app.
 */
@Component
public class FirstAdminRunner implements ApplicationRunner {

    private final AdminBootstrap bootstrap;
    private final String username;
    private final String password;

    public FirstAdminRunner(AdminBootstrap bootstrap,
                            @Value("${aegisops.shield.bootstrap.admin-username:admin}") String username,
                            @Value("${aegisops.shield.bootstrap.admin-password:}") String password) {
        this.bootstrap = bootstrap;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrap.createFirstAdminIfNone(username, password);
    }
}
