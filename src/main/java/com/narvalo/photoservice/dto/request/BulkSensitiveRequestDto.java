package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** Marks many items as sensitive, or no longer sensitive. All-or-nothing: the caller must own every item. */
public record BulkSensitiveRequestDto(
        @NotEmpty(message = "Media IDs are required")
        @Size(max = 500, message = "At most 500 items at once")
        Set<@NotNull UUID> mediaIds,

        @NotNull(message = "Sensitive is required")
        Boolean sensitive) {
}
