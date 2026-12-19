package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** Adds and removes tags on many items at once. All-or-nothing: the caller must own every item. */
public record BulkTagsRequestDto(
        @NotEmpty(message = "Media IDs are required")
        @Size(max = 500, message = "At most 500 items at once")
        Set<@NotNull UUID> mediaIds,

        Set<@NotNull Long> add,

        Set<@NotNull Long> remove) {

    public Set<Long> addOrEmpty() {
        return add != null ? add : Set.of();
    }

    public Set<Long> removeOrEmpty() {
        return remove != null ? remove : Set.of();
    }
}
