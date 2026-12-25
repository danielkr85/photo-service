package com.narvalo.photoservice.dto.album;

import com.narvalo.photoservice.entity.MusicKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** {@code tune} is required for TUNE and ignored otherwise. */
public record AlbumMusicDto(
        @NotNull(message = "Music kind is required")
        MusicKind kind,

        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid tune")
        String tune) {
}
