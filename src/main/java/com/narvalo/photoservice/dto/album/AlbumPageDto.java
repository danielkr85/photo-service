package com.narvalo.photoservice.dto.album;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** One page, {@value AlbumFormats#PAGE_WIDTH} x {@value AlbumFormats#PAGE_HEIGHT} units; later elements lie on top. */
public record AlbumPageDto(
        @NotNull(message = "Page id is required")
        @Pattern(regexp = AlbumFormats.ID, message = "Invalid page id")
        String id,

        @NotNull(message = "Background is required")
        @Valid
        Background background,

        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid transition")
        String transition,

        @NotNull(message = "Elements are required")
        @Size(max = 80, message = "A page holds at most 80 elements")
        List<@NotNull @Valid AlbumElementDto> elements) {

    /**
     * {@code pattern}: a pattern the client draws over the colour; {@code animation}: what moves over both, behind the
     * elements (falling snow). Null for none.
     */
    public record Background(
            @NotNull(message = "Background colour is required")
            @Pattern(regexp = AlbumFormats.COLOR, message = "Colours must look like #a1b2c3")
            String color,

            @Pattern(regexp = AlbumFormats.NAME, message = "Invalid background pattern")
            String pattern,

            @Pattern(regexp = AlbumFormats.NAME, message = "Invalid background animation")
            String animation) { }
}
