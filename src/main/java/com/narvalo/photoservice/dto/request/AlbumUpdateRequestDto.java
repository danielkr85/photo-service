package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.dto.album.AlbumFormats;
import com.narvalo.photoservice.dto.album.AlbumMusicDto;
import com.narvalo.photoservice.dto.album.AlbumPageDto;
import com.narvalo.photoservice.dto.album.AlbumSiteThemeDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Replaces an album's content. {@code version} is the version the changes are based on (409 if it isn't current). */
public record AlbumUpdateRequestDto(
        @NotNull(message = "Version is required")
        Integer version,

        @NotBlank(message = "Title is required")
        @Size(max = 150, message = "Title can have at most 150 characters")
        String title,

        @Size(max = 2000, message = "Description can have at most 2000 characters")
        String description,

        @NotNull(message = "Theme is required")
        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid theme")
        String theme,

        @NotNull(message = "Site theme is required")
        @Valid
        AlbumSiteThemeDto siteTheme,

        @NotNull(message = "Pages are required")
        @Size(min = 1, max = 60, message = "An album has 1 to 60 pages")
        List<@NotNull @Valid AlbumPageDto> pages,

        @NotNull(message = "Music is required")
        @Valid
        AlbumMusicDto music) {
}
