package com.narvalo.photoservice.dto.album;

import jakarta.validation.constraints.Pattern;

/**
 * The look the whole site takes on while the album is open. Either part may be null: then the person looking keeps
 * their own. Palettes are names only the client knows.
 */
public record AlbumSiteThemeDto(
        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid palette")
        String palette,

        @Pattern(regexp = "light|dark", message = "Brightness must be light or dark")
        String brightness) {
}
