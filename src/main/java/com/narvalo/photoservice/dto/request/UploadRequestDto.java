package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Starts an upload. The browser hashes the file first so duplicates are caught before any bytes are sent.
 *
 * @param lastModified the file's last-modified time, used as the capture time when the file has no EXIF date
 */
public record UploadRequestDto(
        @NotBlank(message = "Filename is required")
        @Size(max = 255, message = "Filename must be at most 255 characters")
        String filename,

        @NotNull(message = "Size is required")
        @Positive(message = "Size must be positive")
        @Max(value = 53_687_091_200L, message = "Files larger than 50 GiB are not supported")
        Long size,

        /** May be empty: browsers on Windows send no type for HEIC; the extension decides then. */
        @Size(max = 100, message = "MIME type must be at most 100 characters")
        String mimeType,

        @NotBlank(message = "SHA-256 is required")
        @Pattern(regexp = "^[0-9a-f]{64}$", message = "SHA-256 must be 64 lower-case hex characters")
        String sha256,

        Instant lastModified) {
}
