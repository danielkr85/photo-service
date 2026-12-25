package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Starts uploading a music file (MP3 or M4A, by its file name). */
public record AlbumSongRequestDto(
        @NotBlank(message = "File name is required")
        @Size(max = 255, message = "File name can have at most 255 characters")
        String filename,

        @NotNull(message = "Size is required")
        @Min(value = 1, message = "The file is empty")
        @Max(value = 50L * 1024 * 1024, message = "Songs can be at most 50 MB")
        Long size) {
}
