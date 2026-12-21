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

    public static final String UNSUPPORTED_MESSAGE = "Unsupported file type: photos must be JPEG, PNG, GIF, WebP, "
            + "HEIC, TIFF, BMP or camera RAW; videos MP4, MOV, M4V, 3GP, AVI, MKV or WebM";

    /** Camera RAW: browsers report these as TIFF, something vendor-specific or nothing, so the extension decides. */
    private static final Map<String, Format> RAW = Map.ofEntries(
            Map.entry("dng", new Format("image/x-adobe-dng", "dng", MediaType.PHOTO)),
            Map.entry("cr2", new Format("image/x-canon-cr2", "cr2", MediaType.PHOTO)),
            Map.entry("cr3", new Format("image/x-canon-cr3", "cr3", MediaType.PHOTO)),
            Map.entry("nef", new Format("image/x-nikon-nef", "nef", MediaType.PHOTO)),
            Map.entry("arw", new Format("image/x-sony-arw", "arw", MediaType.PHOTO)),
            Map.entry("raf", new Format("image/x-fuji-raf", "raf", MediaType.PHOTO)),
            Map.entry("orf", new Format("image/x-olympus-orf", "orf", MediaType.PHOTO)),
            Map.entry("rw2", new Format("image/x-panasonic-rw2", "rw2", MediaType.PHOTO)));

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
            Map.entry("bmp", new Format("image/bmp", "bmp", MediaType.PHOTO)),
            Map.entry("mp4", new Format("video/mp4", "mp4", MediaType.VIDEO)),
            Map.entry("m4v", new Format("video/x-m4v", "m4v", MediaType.VIDEO)),
            Map.entry("mov", new Format("video/quicktime", "mov", MediaType.VIDEO)),
            Map.entry("3gp", new Format("video/3gpp", "3gp", MediaType.VIDEO)),
            Map.entry("avi", new Format("video/x-msvideo", "avi", MediaType.VIDEO)),
            Map.entry("mkv", new Format("video/x-matroska", "mkv", MediaType.VIDEO)),
            Map.entry("webm", new Format("video/webm", "webm", MediaType.VIDEO)));

    private static final Map<String, Format> BY_MIME = Map.ofEntries(
            Map.entry("image/jpeg", BY_EXTENSION.get("jpg")),
            Map.entry("image/png", BY_EXTENSION.get("png")),
            Map.entry("image/gif", BY_EXTENSION.get("gif")),
            Map.entry("image/webp", BY_EXTENSION.get("webp")),
            Map.entry("image/heic", BY_EXTENSION.get("heic")),
            Map.entry("image/heif", BY_EXTENSION.get("heif")),
            Map.entry("image/tiff", BY_EXTENSION.get("tif")),
            Map.entry("image/bmp", BY_EXTENSION.get("bmp")),
            Map.entry("video/mp4", BY_EXTENSION.get("mp4")),
            Map.entry("video/x-m4v", BY_EXTENSION.get("m4v")),
            Map.entry("video/quicktime", BY_EXTENSION.get("mov")),
            Map.entry("video/3gpp", BY_EXTENSION.get("3gp")),
            Map.entry("video/x-msvideo", BY_EXTENSION.get("avi")),
            Map.entry("video/avi", BY_EXTENSION.get("avi")),
            Map.entry("video/x-matroska", BY_EXTENSION.get("mkv")),
            Map.entry("video/webm", BY_EXTENSION.get("webm")));

    private MediaFormats() {}

    /** Shown through the preview embedded in the file (see {@code RawPreview}). */
    public static boolean isRaw(String mimeType) {
        return RAW.values().stream().anyMatch(format -> format.mimeType().equals(mimeType));
    }

    /** The format of an upload: RAW by its file extension, others by MIME type or else extension. */
    public static Optional<Format> detect(String mimeType, String filename) {
        int dot = filename.lastIndexOf('.');
        String extension = dot >= 0 ? filename.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (RAW.containsKey(extension)) {
            return Optional.of(RAW.get(extension));
        }
        Format byMime = BY_MIME.get(mimeType == null ? "" : mimeType.strip().toLowerCase(Locale.ROOT));
        if (byMime != null) {
            return Optional.of(byMime);
        }
        return Optional.ofNullable(BY_EXTENSION.get(extension));
    }
}
