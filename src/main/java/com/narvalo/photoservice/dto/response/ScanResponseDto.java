package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.ScanClassification;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.entity.ScanStatus;

import java.time.Instant;
import java.util.Map;

/**
 * A scan and its tallies. {@code classifications} counts items per classification (every key present);
 * {@code newBytes} is the size of the NEW items; {@code imports} counts items by import progress.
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
        Map<ScanClassification, Long> classifications,
        long newBytes,
        Imports imports,
        String error,
        Instant startedAt,
        Instant finishedAt) {

    public record Owner(Long id, String displayName) { }

    public record Imports(long queued, long imported, long failed) { }
}
