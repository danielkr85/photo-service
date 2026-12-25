package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** Shows items of other owners to everyone an album is shared with, or no longer. */
public record AlbumOpenItemsRequestDto(
        @NotEmpty(message = "Media IDs are required")
        @Size(max = 500, message = "At most 500 items at once")
        Set<@NotNull UUID> mediaIds,

        @NotNull(message = "Opened is required")
        Boolean opened) {
}
