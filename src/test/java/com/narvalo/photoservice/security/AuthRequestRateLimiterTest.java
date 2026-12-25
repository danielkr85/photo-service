package com.narvalo.photoservice.security;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link AuthRequestRateLimiter}: 3 requests per client per minute.
 */
class AuthRequestRateLimiterTest {

    private final MutableClock clock = new MutableClock();
    private AuthRequestRateLimiter limiter;

    @BeforeEach
    void setUp() {
        SecurityProperties properties = new SecurityProperties("unused", Duration.ofMinutes(15), Duration.ofDays(14), Duration.ofDays(365),
                true, List.of(), new SecurityProperties.BootstrapAdmin(null, null),
                new SecurityProperties.Google(null), new SecurityProperties.RateLimit(3, 5, Duration.ofMinutes(15)));
        limiter = new AuthRequestRateLimiter(properties, clock);
    }

    @Test
    void allowsTheLimit_thenRejectsUntilTheWindowEnds() {
        limiter.acquire("10.0.0.1");
        limiter.acquire("10.0.0.1");
        limiter.acquire("10.0.0.1");

        clock.advance(Duration.ofSeconds(20));
        TooManyRequestsException ex = assertThrows(TooManyRequestsException.class, () -> limiter.acquire("10.0.0.1"));
        assertEquals(Duration.ofSeconds(40), ex.getRetryAfter());

        clock.advance(Duration.ofSeconds(40));
        assertDoesNotThrow(() -> limiter.acquire("10.0.0.1"));
    }

    @Test
    void clientsAreLimitedIndependently() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire("10.0.0.1");
        }
        assertThrows(TooManyRequestsException.class, () -> limiter.acquire("10.0.0.1"));

        assertDoesNotThrow(() -> limiter.acquire("10.0.0.2"));
    }
}
