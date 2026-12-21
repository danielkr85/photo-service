package com.narvalo.photoservice.processing;

import java.time.Instant;

/** What processing learned about an original, photo or video. Null fields are stored as null. */
public record MediaFacts(
        Integer width,
        Integer height,
        Long durationMs,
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
        String videoCodec,
        String audioCodec,
        Long dhash) {

    public static MediaFacts photo(PhotoMetadata m, int width, int height, Long dhash) {
        return new MediaFacts(width, height, null, m.takenAt(), m.cameraMake(), m.cameraModel(), m.lens(), m.iso(),
                m.fNumber(), m.exposureTime(), m.focalLength(), m.latitude(), m.longitude(), null, null, dhash);
    }

    public static MediaFacts video(VideoInfo v) {
        return new MediaFacts(v.width(), v.height(), v.durationMs(), v.takenAt(), v.make(), v.model(), null, null,
                null, null, null, v.latitude(), v.longitude(), v.videoCodec(), v.audioCodec(), null);
    }
}
