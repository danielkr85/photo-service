package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Replaces an item's tags as a whole. */
public record MediaTagsRequestDto(
        @NotNull(message = "Tag IDs are required")
        @Size(max = 100, message = "At most 100 tags per item")
        Set<@NotNull Long> tagIds) {
}
