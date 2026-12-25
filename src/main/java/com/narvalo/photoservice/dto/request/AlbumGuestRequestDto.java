package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Someone new to share an album with, who signs in with a personal link. */
public record AlbumGuestRequestDto(
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name must be at most 100 characters")
        String displayName) {
}
