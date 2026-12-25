package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.Set;

/** Replaces who an album is shared with; two empty lists make it private. */
public record AlbumSharingRequestDto(
        @NotNull(message = "Group ids are required")
        Set<@NotNull Long> groupIds,

        @NotNull(message = "User ids are required")
        Set<@NotNull Long> userIds) {
}
