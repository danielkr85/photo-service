package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.ScanDateSource;

import com.narvalo.photoservice.entity.ImportStatus;
import com.narvalo.photoservice.entity.ScanClassification;

import java.time.Instant;
import java.util.UUID;

/**
 * One scanned file. IN_LIBRARY items link the library item ({@code matchedMediaId}); DUPLICATE_IN_SCAN items the
 * first copy in this scan ({@code matchedItemId}, {@code matchedPath}). Both are candidates for deletion at the
 * source, except when {@code matchedInTrash}: the library copy will be removed for good unless it is restored.
 * {@code takenAt} is the capture time an imported file gets if it has no date of its own; from a Google Takeout (TAKEOUT) also
 * if its own is more than a day off. The location and description are from there too, for files without their own.
 */
public record ScanItemDto(
        Long id,
        String path,
        long sizeBytes,
        Instant lastModified,
        Instant takenAt,
        ScanDateSource takenAtSource,
        Double latitude,
        Double longitude,
        String description,
        boolean sensitive,
        String sha256,
        ScanClassification classification,
        UUID matchedMediaId,
        boolean matchedInTrash,
        Long matchedItemId,
        String matchedPath,
        ImportStatus importStatus,
        UUID importedMediaId,
        String error) {
}
