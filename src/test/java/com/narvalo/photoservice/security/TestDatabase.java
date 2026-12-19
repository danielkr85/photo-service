package com.narvalo.photoservice.security;

import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.UserRepository;
import org.springframework.context.ApplicationContext;

/**
 * Resets shared state between integration tests: empties the test database (children before parents) and the
 * in-memory auth rate limits, which would otherwise carry over within the shared application context.
 */
public final class TestDatabase {

    private TestDatabase() {}

    public static void clear(ApplicationContext context) {
        context.getBean(AuthRequestRateLimiter.class).reset();
        context.getBean(LoginAttemptThrottle.class).reset();
        context.getBean(GroupRepository.class).deleteAll();
        context.getBean(RefreshTokenRepository.class).deleteAll();
        context.getBean(UserRepository.class).deleteAll();
    }
}
