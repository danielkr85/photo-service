package com.narvalo.photoservice.processing;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.GeoLocation;
import com.drew.lang.Rational;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Reads EXIF/XMP from photos (JPEG, HEIC, PNG, WebP, TIFF...) with metadata-extractor. Never throws. */
@Slf4j
public final class MetadataReader {

    private static final DateTimeFormatter EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");

    private MetadataReader() {}

    public static PhotoMetadata read(Path file, ZoneId defaultZone) {
        Metadata metadata;
        try {
            metadata = ImageMetadataReader.readMetadata(file.toFile());
        } catch (Exception e) {
            log.debug("No readable metadata in {}: {}", file.getFileName(), e.getMessage());
            return PhotoMetadata.empty();
        }
        ExifIFD0Directory ifd0 = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        ExifSubIFDDirectory sub = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        GpsDirectory gps = metadata.getFirstDirectoryOfType(GpsDirectory.class);

        GeoLocation location = gps != null ? gps.getGeoLocation() : null;
        boolean hasLocation = location != null && !location.isZero();
        return new PhotoMetadata(
                takenAt(sub, ifd0, defaultZone),
                clean(string(ifd0, ExifDirectoryBase.TAG_MAKE), 100),
                clean(string(ifd0, ExifDirectoryBase.TAG_MODEL), 100),
                clean(string(sub, ExifDirectoryBase.TAG_LENS_MODEL), 200),
                integer(sub, ExifDirectoryBase.TAG_ISO_EQUIVALENT),
                decimal(sub, ExifDirectoryBase.TAG_FNUMBER),
                exposure(sub),
                decimal(sub, ExifDirectoryBase.TAG_FOCAL_LENGTH),
                hasLocation ? location.getLatitude() : null,
                hasLocation ? location.getLongitude() : null,
                orientation(ifd0));
    }

    /** DateTimeOriginal, with OffsetTimeOriginal when the camera wrote one, else in the household zone. */
    static Instant takenAt(Directory sub, Directory ifd0, ZoneId defaultZone) {
        String value = string(sub, ExifDirectoryBase.TAG_DATETIME_ORIGINAL);
        String offset = string(sub, ExifDirectoryBase.TAG_TIME_ZONE_ORIGINAL);
        if (value == null) {
            value = string(sub, ExifDirectoryBase.TAG_DATETIME_DIGITIZED);
            offset = string(sub, ExifDirectoryBase.TAG_TIME_ZONE_DIGITIZED);
        }
        if (value == null) {
            value = string(ifd0, ExifDirectoryBase.TAG_DATETIME);
            offset = string(ifd0, ExifDirectoryBase.TAG_TIME_ZONE);
        }
        if (value == null) {
            return null;
        }
        try {
            LocalDateTime local = LocalDateTime.parse(value.strip(), EXIF_DATE);
            if (local.getYear() < 1826) { // "0000:00:00" placeholders and other junk
                return null;
            }
            ZoneId zone = defaultZone;
            if (offset != null && !offset.isBlank()) {
                try {
                    zone = ZoneOffset.of(offset.strip());
                } catch (Exception ignored) {
                    // malformed offset: keep the default zone
                }
            }
            return local.atZone(zone).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static int orientation(Directory ifd0) {
        Integer value = integer(ifd0, ExifDirectoryBase.TAG_ORIENTATION);
        return value != null && value >= 1 && value <= 8 ? value : 1;
    }

    private static String exposure(Directory sub) {
        if (sub == null || !sub.containsTag(ExifDirectoryBase.TAG_EXPOSURE_TIME)) {
            return null;
        }
        Rational r = sub.getRational(ExifDirectoryBase.TAG_EXPOSURE_TIME);
        if (r == null || r.getDenominator() == 0) {
            return null;
        }
        if (r.doubleValue() >= 1) {
            return trimNumber(r.doubleValue());
        }
        Rational simple = r.getSimplifiedInstance();
        return simple.getNumerator() == 1 ? "1/" + simple.getDenominator()
                : "1/" + Math.round(1 / r.doubleValue());
    }

    private static String trimNumber(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private static String string(Directory dir, int tag) {
        return dir != null ? dir.getString(tag) : null;
    }

    private static Integer integer(Directory dir, int tag) {
        try {
            return dir != null && dir.containsTag(tag) ? dir.getInteger(tag) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Double decimal(Directory dir, int tag) {
        try {
            if (dir == null || !dir.containsTag(tag)) {
                return null;
            }
            double value = dir.getDouble(tag);
            return Double.isFinite(value) && value > 0 ? Math.round(value * 100) / 100.0 : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String clean(String value, int max) {
        if (value == null) {
            return null;
        }
        String stripped = value.replace("\u0000", "").strip();
        if (stripped.isEmpty()) {
            return null;
        }
        return stripped.length() > max ? stripped.substring(0, max) : stripped;
    }
}
