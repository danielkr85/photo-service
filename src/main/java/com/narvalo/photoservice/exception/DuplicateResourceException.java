package com.narvalo.photoservice.exception;

/**
 * Thrown when a create/update would duplicate a value that must be unique. Mapped to 409 Conflict.
 */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
