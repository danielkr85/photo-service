package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.entity.ScanSource;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Starts a scan. LOCAL: {@code root} is a folder below the import root (absolute, or relative to it; empty = the
 * whole import root). BROWSER: {@code root} is the name of the folder the admin picked (display only). S3:
 * {@code bucket} and optional {@code prefix}. Imported items will belong to {@code targetOwnerId}.
 */
public record ScanRequestDto(
        @NotNull(message = "Source is required") ScanSource source,
        @Size(max = 1024, message = "Folder must be at most 1024 characters") String root,
        @Size(max = 255, message = "Bucket must be at most 255 characters") String bucket,
        @Size(max = 1024, message = "Prefix must be at most 1024 characters") String prefix,
        @NotNull(message = "Owner is required") Long targetOwnerId) {
}
