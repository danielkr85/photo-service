package com.narvalo.photoservice.exception;

import lombok.Getter;

import java.time.Duration;

/**
 * Thrown when a client exceeds a rate limit (too many auth requests, or too many failed sign-ins for one email).
 * Mapped to 429 Too Many Requests with a {@code Retry-After} header.
 */
@Getter
public class TooManyRequestsException extends RuntimeException {

    /** When the client may try again. */
    private final Duration retryAfter;

    public TooManyRequestsException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    /** The wait rounded up to whole seconds, at least 1, as sent in {@code Retry-After}. */
    public long retryAfterSeconds() {
        long seconds = retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0);
        return Math.max(1, seconds);
    }
}
