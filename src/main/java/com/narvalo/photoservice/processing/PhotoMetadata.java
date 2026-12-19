package com.narvalo.photoservice.processing;

import java.time.Instant;

/** What we learn from a photo's own metadata. Every field may be null. */
public record PhotoMetadata(
        Instant takenAt,
        String cameraMake,
        String cameraModel,
        String lens,
        Integer iso,
        Double fNumber,
        String exposureTime,
        Double focalLength,
        Double latitude,
        Double longitude,
        /** EXIF orientation 1–8; 5–8 mean the stored pixels are rotated a quarter turn. */
        int orientation) {

    public static PhotoMetadata empty() {
        return new PhotoMetadata(null, null, null, null, null, null, null, null, null, null, 1);
    }

    public boolean swapsDimensions() {
        return orientation >= 5 && orientation <= 8;
    }
}
