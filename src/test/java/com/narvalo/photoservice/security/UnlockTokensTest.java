package com.narvalo.photoservice.security;

import org.junit.jupiter.api.Test;

import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnlockTokensTest {

    private final MutableClock clock = new MutableClock();
    private final UnlockTokens tokens = withSecret("0123456789abcdef0123456789abcdef");

    @Test
    void lastsTenMinutesToTheSecond() {
        UnlockTokens.Issued issued = tokens.issue(7);
        assertEquals(clock.instant().plus(Duration.ofMinutes(10)), issued.expiresAt());

        clock.advance(Duration.ofMinutes(10).minusSeconds(1));
        assertTrue(tokens.isValid(issued.token(), 7));
        clock.advance(Duration.ofSeconds(2));
        assertFalse(tokens.isValid(issued.token(), 7));
    }

    @Test
    void onlyForItsUserAndKey() {
        String token = tokens.issue(7).token();
        assertFalse(tokens.isValid(token, 8));
        assertFalse(withSecret("another-secret-another-secret-32").isValid(token, 7));
        assertFalse(tokens.isValid(null, 7));
        assertFalse(tokens.isValid("nonsense", 7));
    }

    private UnlockTokens withSecret(String secret) {
        return new UnlockTokens(new SecretKeySpec(secret.getBytes(), "HmacSHA256"), clock);
    }
}
