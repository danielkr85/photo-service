package com.narvalo.photoservice.exception;

/** The item is sensitive and the caller hasn't unlocked sensitive items with their PIN. Mapped to 423 Locked. */
public class LockedException extends RuntimeException {

    public LockedException(String message) {
        super(message);
    }
}
