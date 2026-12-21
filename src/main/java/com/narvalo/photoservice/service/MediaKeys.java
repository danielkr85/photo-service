package com.narvalo.photoservice.service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Bucket keys for originals and the file-date rule shared by uploads and imports. */
public final class MediaKeys {

    /** Earliest plausible capture time; older file dates (e.g. 1970 from a reset clock) are ignored. */
    private static final Instant EARLIEST = Instant.parse("1826-01-01T00:00:00Z");

    private MediaKeys() {}

    /** {@code originals/yyyy/mm/{id}.{ext}}, by the time the item was added. Keys never contain user data. */
    public static String originalKey(UUID id, String extension, Instant now) {
        ZonedDateTime utc = now.atZone(ZoneOffset.UTC);
        return "originals/%d/%02d/%s.%s".formatted(utc.getYear(), utc.getMonthValue(), id, extension);
    }

    /** A file's modification time if it could be when the photo was taken, else null. */
    public static Instant plausibleFileDate(Instant lastModified, Instant now) {
        if (lastModified == null || !lastModified.isAfter(EARLIEST) || lastModified.isAfter(now)) {
            return null;
        }
        return lastModified.truncatedTo(ChronoUnit.MICROS);
    }

    /** The last path segment, for display and download names. */
    public static String fileName(String path) {
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        String name = trimmed.substring(slash + 1);
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }
}
