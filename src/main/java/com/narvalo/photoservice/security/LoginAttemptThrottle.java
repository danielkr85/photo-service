package com.narvalo.photoservice.security;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.exception.TooManyRequestsException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Locks password sign-in for an email after too many consecutive failures, from any address, so guesses can't be
 * spread across IPs. Unknown emails are tracked the same way, so a lock never reveals whether an account exists.
 * While locked, even the correct password is refused. Google sign-in is unaffected.
 * <p>
 * Keys are normalized emails, or {@code pin:<user id>} for the PIN that unlocks sensitive items. State lives in memory: right for a single instance; a restart clears it.
 */
@Component
@RequiredArgsConstructor
public class LoginAttemptThrottle {

    private final SecurityProperties properties;
    private final Clock clock;

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private volatile Instant lastSweep = Instant.EPOCH;

    /** @throws TooManyRequestsException while {@code email} is locked */
    public void checkAllowed(String email) {
        Instant now = clock.instant();
        Attempts current = attempts.get(email);
        if (current != null && current.isLocked(now)) {
            Duration remaining = Duration.between(now, current.lockedUntil());
            long minutes = Math.max(1, (remaining.toSeconds() + 59) / 60);
            throw new TooManyRequestsException("Too many failed " + (email.startsWith("pin:") ? "PIN" : "sign-in") + " attempts. Try again in " + minutes
                    + (minutes == 1 ? " minute." : " minutes."), remaining);
        }
    }

    /**
     * Records a failed password login.
     *
     * @return true if this failure locked the email
     */
    public boolean recordFailure(String email) {
        Instant now = clock.instant();
        sweep(now);
        Duration lockout = properties.rateLimit().loginLockout();
        int maxFailures = properties.rateLimit().maxFailedLogins();
        Attempts updated = attempts.compute(email, (key, current) -> {
            Attempts base = current == null || current.isStale(now, lockout) ? new Attempts(now, 0, null) : current;
            int failures = base.failures() + 1;
            return new Attempts(base.windowStart(), failures, failures >= maxFailures ? now.plus(lockout) : null);
        });
        return updated.isLocked(now);
    }

    /** A successful login clears the email's failures. */
    public void recordSuccess(String email) {
        attempts.remove(email);
    }

    /** Forgets every email (tests). */
    public void reset() {
        attempts.clear();
    }

    private void sweep(Instant now) {
        Duration lockout = properties.rateLimit().loginLockout();
        if (now.isAfter(lastSweep.plus(lockout))) {
            lastSweep = now;
            attempts.values().removeIf(entry -> entry.isStale(now, lockout));
        }
    }

    /**
     * @param windowStart first failure of the current run; failures older than the lockout duration are forgotten
     * @param lockedUntil set once the run reaches the maximum
     */
    private record Attempts(Instant windowStart, int failures, Instant lockedUntil) {

        boolean isLocked(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }

        boolean isStale(Instant now, Duration lockout) {
            return lockedUntil != null ? !now.isBefore(lockedUntil) : !now.isBefore(windowStart.plus(lockout));
        }
    }
}
