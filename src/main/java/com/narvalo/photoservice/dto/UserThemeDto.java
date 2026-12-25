package com.narvalo.photoservice.dto;

import com.narvalo.photoservice.dto.album.AlbumFormats;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** How a user likes the site to look. Palettes are names only the client knows; "auto" follows the device. */
public record UserThemeDto(
        @NotNull(message = "Palette is required")
        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid palette")
        String palette,

        @NotNull(message = "Brightness is required")
        @Pattern(regexp = "light|dark|auto", message = "Brightness must be light, dark or auto")
        String brightness) {
}
