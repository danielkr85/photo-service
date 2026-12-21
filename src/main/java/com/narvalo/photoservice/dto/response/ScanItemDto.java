package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.ImportStatus;
import com.narvalo.photoservice.entity.ScanClassification;

import java.time.Instant;
import java.util.UUID;

/**
 * One scanned file. IN_LIBRARY items link the library item ({@code matchedMediaId}); DUPLICATE_IN_SCAN items the
 * first copy in this scan ({@code matchedItemId}, {@code matchedPath}). Both are candidates for deletion at the
 * source.
 */
public record ScanItemDto(
        Long id,
        String path,
        long sizeBytes,
        Instant lastModified,
        String sha256,
        ScanClassification classification,
        UUID matchedMediaId,
        Long matchedItemId,
        String matchedPath,
        ImportStatus importStatus,
        UUID importedMediaId,
        String error) {
}
