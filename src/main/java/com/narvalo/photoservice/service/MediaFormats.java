package com.narvalo.photoservice.service;

import com.narvalo.photoservice.entity.MediaType;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * File types the library accepts. Browsers often send an empty or generic type (HEIC on Windows), so the
 * extension decides when the MIME type is unknown.
 */
public final class MediaFormats {

    public record Format(String mimeType, String extension, MediaType type) { }

    private static final Map<String, Format> BY_EXTENSION = Map.ofEntries(
            Map.entry("jpg", new Format("image/jpeg", "jpg", MediaType.PHOTO)),
            Map.entry("jpeg", new Format("image/jpeg", "jpg", MediaType.PHOTO)),
            Map.entry("png", new Format("image/png", "png", MediaType.PHOTO)),
            Map.entry("gif", new Format("image/gif", "gif", MediaType.PHOTO)),
            Map.entry("webp", new Format("image/webp", "webp", MediaType.PHOTO)),
            Map.entry("heic", new Format("image/heic", "heic", MediaType.PHOTO)),
            Map.entry("heif", new Format("image/heif", "heif", MediaType.PHOTO)),
            Map.entry("tif", new Format("image/tiff", "tif", MediaType.PHOTO)),
            Map.entry("tiff", new Format("image/tiff", "tif", MediaType.PHOTO)),
            Map.entry("bmp", new Format("image/bmp", "bmp", MediaType.PHOTO)));

    private static final Map<String, Format> BY_MIME = Map.of(
            "image/jpeg", BY_EXTENSION.get("jpg"),
            "image/png", BY_EXTENSION.get("png"),
            "image/gif", BY_EXTENSION.get("gif"),
            "image/webp", BY_EXTENSION.get("webp"),
            "image/heic", BY_EXTENSION.get("heic"),
            "image/heif", BY_EXTENSION.get("heif"),
            "image/tiff", BY_EXTENSION.get("tif"),
            "image/bmp", BY_EXTENSION.get("bmp"));

    private MediaFormats() {}

    /** The format of an upload, from its MIME type or else its file extension. */
    public static Optional<Format> detect(String mimeType, String filename) {
        Format byMime = BY_MIME.get(mimeType == null ? "" : mimeType.strip().toLowerCase(Locale.ROOT));
        if (byMime != null) {
            return Optional.of(byMime);
        }
        int dot = filename.lastIndexOf('.');
        String extension = dot >= 0 ? filename.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        return Optional.ofNullable(BY_EXTENSION.get(extension));
    }
}
