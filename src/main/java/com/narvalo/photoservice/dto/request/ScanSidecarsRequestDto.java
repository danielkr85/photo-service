package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.scanning.TakeoutSidecar;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** JSON files a browser scan found, with their contents: the server picks out the Google Takeout ones. */
public record ScanSidecarsRequestDto(
        @NotNull(message = "Files are required")
        @Size(min = 1, max = 500, message = "Send between 1 and 500 files at a time")
        List<@Valid @NotNull Sidecar> files) {

    public record Sidecar(
            @NotBlank(message = "Path is required")
            @Size(max = 2048, message = "Path must be at most 2048 characters") String path,
            @NotNull(message = "Content is required")
            @Size(max = TakeoutSidecar.MAX_LENGTH, message = "A file can be at most 100,000 characters")
            String content) {
    }
}
