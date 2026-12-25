package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.dto.album.AlbumFormats;
import com.narvalo.photoservice.dto.album.AlbumPageDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** A new album with its first pages. It is shared with nobody yet. */
public record AlbumCreateRequestDto(
        @NotBlank(message = "Title is required")
        @Size(max = 150, message = "Title can have at most 150 characters")
        String title,

        @NotNull(message = "Theme is required")
        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid theme")
        String theme,

        @NotNull(message = "Pages are required")
        @Size(min = 1, max = 60, message = "An album has 1 to 60 pages")
        List<@NotNull @Valid AlbumPageDto> pages) {
}
