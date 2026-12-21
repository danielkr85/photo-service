package com.narvalo.photoservice.processing;

import java.nio.file.Path;

/** Makes downscaled, upright, metadata-free copies of photos (thumbnails and previews). */
public interface ImageResizer {

    /**
     * Writes a copy of {@code source} whose longest edge is at most {@code maxEdge} (never enlarged), rotated
     * upright according to its EXIF orientation, without metadata (so GPS never leaks into derivatives).
     *
     * @param target the file name without extension; the implementation adds its own
     * @throws UnsupportedMediaException if this resizer can't decode the format (not worth retrying)
     */
    Resized resize(Path source, String mimeType, Path target, int maxEdge, int orientation) throws Exception;

    /** Pixel size of the stored image, before any EXIF rotation. */
    Dimensions dimensions(Path source, String mimeType) throws Exception;

    /** Loads a thumbnail this resizer made, to compute its perceptual hash. */
    java.awt.image.BufferedImage open(Path thumbnail) throws Exception;

    /** Name for logs. */
    String name();

    record Resized(Path file, String mimeType, int width, int height) { }

    record Dimensions(int width, int height) { }
}
