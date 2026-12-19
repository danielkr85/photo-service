package com.narvalo.photoservice.security;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.exception.TooManyRequestsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caps how many requests one client may make to the {@code /api/v1/auth} endpoints per minute (fixed one-minute
 * windows). The client key is the remote address; behind the reverse proxy that is the real client IP, taken from
 * {@code X-Forwarded-For} by {@code server.forward-headers-strategy}.
 * <p>
 * State lives in memory: right for a single instance, and a restart simply clears it.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AuthRequestRateLimiter {

    static final Duration WINDOW = Duration.ofMinutes(1);

    private final SecurityProperties properties;
    private final Clock clock;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private volatile Instant lastSweep = Instant.EPOCH;

    /**
     * Counts one request from {@code client}.
     *
     * @throws TooManyRequestsException when the client has used up its requests for the current minute
     */
    public void acquire(String client) {
        Instant now = clock.instant();
        sweep(now);
        Window window = windows.compute(client, (key, current) ->
                current == null || current.isOver(now) ? new Window(now, 1) : current.next());
        if (window.count() > properties.rateLimit().authRequestsPerMinute()) {
            if (window.count() == properties.rateLimit().authRequestsPerMinute() + 1) {
                log.warn("Auth rate limit reached for client {}", client);
            }
            throw new TooManyRequestsException("Too many requests. Please wait a minute and try again.",
                    Duration.between(now, window.end()));
        }
    }

    /** Forgets every client (tests). */
    public void reset() {
        windows.clear();
    }

    /** Drops finished windows once per window length, so the map only holds recently active clients. */
    private void sweep(Instant now) {
        if (now.isAfter(lastSweep.plus(WINDOW))) {
            lastSweep = now;
            windows.values().removeIf(window -> window.isOver(now));
        }
    }

    private record Window(Instant start, int count) {
        Instant end() {
            return start.plus(WINDOW);
        }

        boolean isOver(Instant now) {
            return !now.isBefore(end());
        }

        Window next() {
            return new Window(start, count + 1);
        }
    }
}
