package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** The items a bulk action (trash, restore) applies to. All-or-nothing. */
public record MediaIdsRequestDto(
        @NotEmpty(message = "Media IDs are required")
        @Size(max = 500, message = "At most 500 items at once")
        Set<@NotNull UUID> mediaIds) {
}
