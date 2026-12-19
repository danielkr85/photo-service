package com.narvalo.photoservice.exception;

/**
 * Thrown when the caller can see a resource but their role doesn't allow the action (e.g. a VIEWER editing a
 * shared account). Mapped to 403 Forbidden with this exception's message.
 * <p>
 * Resources the caller cannot see at all are reported as {@link ResourceNotFoundException} instead, so their
 * existence isn't revealed.
 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
