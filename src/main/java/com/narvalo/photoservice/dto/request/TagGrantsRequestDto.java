package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.Set;

/** Replaces the groups a tag is shared with. */
public record TagGrantsRequestDto(
        @NotNull(message = "Group IDs are required")
        Set<@NotNull Long> groupIds) {
}
