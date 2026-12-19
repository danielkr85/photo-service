package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * The owner's editable fields. {@code title} and {@code description} are replaced (blank or null clears them);
 * {@code takenAt} is only changed when present.
 */
public record MediaUpdateRequestDto(
        @Size(max = 255, message = "Title must be at most 255 characters")
        String title,

        @Size(max = 4000, message = "Description must be at most 4000 characters")
        String description,

        Instant takenAt) {
}
