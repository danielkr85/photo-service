package com.narvalo.photoservice.config;

import com.narvalo.photoservice.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the first admin at startup from {@code APP_ADMIN_EMAIL} / {@code APP_ADMIN_PASSWORD} when no admin
 * exists yet. With no public sign-up, this is how the first user gets in.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AdminBootstrapRunner implements ApplicationRunner {

    private final SecurityProperties properties;
    private final UserService userService;

    @Override
    public void run(ApplicationArguments args) {
        SecurityProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (!admin.isConfigured()) {
            log.debug("No bootstrap admin configured");
            return;
        }
        userService.ensureBootstrapAdmin(admin.email(), admin.password());
    }
}
