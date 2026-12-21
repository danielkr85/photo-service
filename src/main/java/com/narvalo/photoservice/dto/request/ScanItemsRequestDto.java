package com.narvalo.photoservice.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * A batch of files a browser scan found. {@code sha256} is required for photos and videos and omitted for other
 * files (classified UNSUPPORTED); {@code error} says why the browser couldn't read a file.
 */
public record ScanItemsRequestDto(
        @NotNull(message = "Items are required")
        @Size(min = 1, max = 1000, message = "Send between 1 and 1000 items at a time")
        List<@Valid @NotNull Item> items) {

    public record Item(
            @NotBlank(message = "Path is required")
            @Size(max = 2048, message = "Path must be at most 2048 characters") String path,
            @PositiveOrZero(message = "Size can't be negative") long size,
            Instant lastModified,
            @Pattern(regexp = "^[0-9a-f]{64}$", message = "SHA-256 must be 64 lower-case hex characters")
            String sha256,
            @Size(max = 500, message = "Error must be at most 500 characters") String error) {
    }
}
