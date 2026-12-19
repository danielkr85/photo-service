package com.narvalo.photoservice.exception;

import lombok.Getter;

import java.util.UUID;

/** 409: the uploaded file (same SHA-256) is already in the library. */
@Getter
public class DuplicateMediaException extends DuplicateResourceException {

    /** The existing item, or null if the caller may not see it (its existence is still revealed by the 409). */
    private final UUID existingMediaId;

    public DuplicateMediaException(String message, UUID existingMediaId) {
        super(message);
        this.existingMediaId = existingMediaId;
    }
}
