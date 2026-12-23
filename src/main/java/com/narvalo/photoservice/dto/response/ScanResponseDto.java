package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.ScanClassification;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.entity.ScanStatus;

import java.time.Instant;
import java.util.Map;

/**
 * A scan and its tallies. {@code classifications} counts items per classification (every key present);
 * {@code newBytes} is the size of the NEW items; {@code imports} counts items by import progress. {@code reading} is
 * the file a running LOCAL or S3 scan is reading to hash it, or null.
 */
public record ScanResponseDto(
        Long id,
        ScanSource source,
        String root,
        String bucket,
        String prefix,
        ScanStatus status,
        Owner targetOwner,
        int filesFound,
        int filesProcessed,
        Reading reading,
        Map<ScanClassification, Long> classifications,
        long newBytes,
        Imports imports,
        String error,
        Instant startedAt,
        Instant finishedAt) {

    public record Owner(Long id, String displayName) { }

    /** A file being read: {@code bytesRead} of {@code size} so far, since {@code startedAt}. */
    public record Reading(String path, long bytesRead, long size, Instant startedAt) { }

    /**
     * {@code queued}: on their way in; {@code uploading} of those still wait for (or are in) the browser's upload,
     * the rest wait for processing. {@code withoutPreview}: imported, in the library, but processing failed (see
     * the item's error and the failed jobs).
     */
    public record Imports(long queued, long uploading, long imported, long withoutPreview, long failed) { }
}
