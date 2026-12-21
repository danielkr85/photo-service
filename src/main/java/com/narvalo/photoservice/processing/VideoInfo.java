package com.narvalo.photoservice.processing;

import java.time.Instant;

/**
 * What ffprobe tells us about a video. {@code width}/{@code height} are upright (rotation applied). Any field may be
 * null.
 */
public record VideoInfo(
        String container,
        String videoCodec,
        String pixelFormat,
        String audioCodec,
        Integer width,
        Integer height,
        Long durationMs,
        Instant takenAt,
        Double latitude,
        Double longitude,
        String make,
        String model) {

    /**
     * Whether every current browser plays the original as is: H.264 (8-bit 4:2:0) in an MP4/MOV container, with no
     * audio or AAC/MP3 audio. Anything else (HEVC from iPhones, AVI, MKV, 10-bit video) gets an H.264 copy.
     */
    public boolean browserSafe(String extension) {
        boolean container = extension != null && switch (extension) {
            case "mp4", "m4v", "mov" -> true;
            default -> false;
        };
        boolean video = "h264".equals(videoCodec)
                && (pixelFormat == null || pixelFormat.equals("yuv420p") || pixelFormat.equals("yuvj420p"));
        boolean audio = audioCodec == null || audioCodec.equals("aac") || audioCodec.equals("mp3");
        return container && video && audio;
    }
}
