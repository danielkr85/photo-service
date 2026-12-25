package com.narvalo.photoservice.security;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link LoginAttemptThrottle}: 3 failures lock an email for 10 minutes.
 */
class LoginAttemptThrottleTest {

    private static final String EMAIL = "alice@example.com";

    private final MutableClock clock = new MutableClock();
    private LoginAttemptThrottle throttle;

    @BeforeEach
    void setUp() {
        SecurityProperties properties = new SecurityProperties("unused", Duration.ofMinutes(15), Duration.ofDays(14), Duration.ofDays(365),
                true, List.of(), new SecurityProperties.BootstrapAdmin(null, null),
                new SecurityProperties.Google(null), new SecurityProperties.RateLimit(20, 3, Duration.ofMinutes(10)));
        throttle = new LoginAttemptThrottle(properties, clock);
    }

    @Test
    void locksAfterMaxFailures_andReportsRemainingTime() {
        assertFalse(throttle.recordFailure(EMAIL));
        assertFalse(throttle.recordFailure(EMAIL));
        assertDoesNotThrow(() -> throttle.checkAllowed(EMAIL));

        assertTrue(throttle.recordFailure(EMAIL));

        clock.advance(Duration.ofMinutes(4));
        TooManyRequestsException ex = assertThrows(TooManyRequestsException.class, () -> throttle.checkAllowed(EMAIL));
        assertEquals(Duration.ofMinutes(6), ex.getRetryAfter());
        assertEquals("Too many failed sign-in attempts. Try again in 6 minutes.", ex.getMessage());
    }

    @Test
    void lockExpires_andCountingStartsAgain() {
        lock();
        clock.advance(Duration.ofMinutes(10));

        assertDoesNotThrow(() -> throttle.checkAllowed(EMAIL));
        assertFalse(throttle.recordFailure(EMAIL));
        assertFalse(throttle.recordFailure(EMAIL));
    }

    @Test
    void success_clearsFailures() {
        throttle.recordFailure(EMAIL);
        throttle.recordFailure(EMAIL);
        throttle.recordSuccess(EMAIL);

        assertFalse(throttle.recordFailure(EMAIL));
        assertFalse(throttle.recordFailure(EMAIL));
    }

    @Test
    void failuresOutsideTheWindow_areForgotten() {
        throttle.recordFailure(EMAIL);
        throttle.recordFailure(EMAIL);
        clock.advance(Duration.ofMinutes(10));

        assertFalse(throttle.recordFailure(EMAIL));
    }

    @Test
    void emailsAreTrackedIndependently() {
        lock();

        assertDoesNotThrow(() -> throttle.checkAllowed("bob@example.com"));
    }

    @Test
    void lastMinute_saysOneMinute() {
        lock();
        clock.advance(Duration.ofMinutes(9).plusSeconds(30));

        TooManyRequestsException ex = assertThrows(TooManyRequestsException.class, () -> throttle.checkAllowed(EMAIL));
        assertEquals("Too many failed sign-in attempts. Try again in 1 minute.", ex.getMessage());
        assertEquals(30, ex.retryAfterSeconds());
    }

    private void lock() {
        throttle.recordFailure(EMAIL);
        throttle.recordFailure(EMAIL);
        assertTrue(throttle.recordFailure(EMAIL));
    }
}
