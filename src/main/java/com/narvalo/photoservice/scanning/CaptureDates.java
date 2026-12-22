package com.narvalo.photoservice.scanning;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dates a scanned file can carry besides its contents, for files with no capture date of their own: a modification
 * time saved as an S3 object tag when the file was uploaded there, or a {@code year=/month=/day=} folder.
 */
public final class CaptureDates {

    /** Tag names that hold the file's original modification time, compared ignoring case. */
    static final Set<String> TIME_TAGS = Set.of("modification_time", "mtime");

    private static final Pattern FOLDER =
            Pattern.compile("(?:^|/)year=(\\d{4})/month=(\\d{1,2})/day=(\\d{1,2})/");
    private static final Pattern EPOCH_SECONDS = Pattern.compile("\\d{9,11}(\\.\\d+)?");
    private static final Pattern EXIF_STYLE = Pattern.compile("(\\d{4}):(\\d{2}):(\\d{2})([ T].*)");
    /** A folder only names the day: noon keeps it on that day whichever zone it was written in. */
    private static final LocalTime FOLDER_TIME = LocalTime.NOON;

    private CaptureDates() {}

    /** The modification time from a file's tags, if one is there and readable. */
    public static Optional<Instant> fromTags(Map<String, String> tags, ZoneId zone) {
        return tags.entrySet().stream()
                .filter(e -> TIME_TAGS.contains(e.getKey().toLowerCase(Locale.ROOT)))
                .map(e -> parse(e.getValue(), zone))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /** Noon of the day named by {@code year=…/month=…/day=…/} folders in the path, if there are such folders. */
    public static Optional<Instant> fromFolder(String path, ZoneId zone) {
        Matcher m = FOLDER.matcher(path);
        if (!m.find()) {
            return Optional.empty();
        }
        try {
            LocalDate day = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
            return Optional.of(day.atTime(FOLDER_TIME).atZone(zone).toInstant());
        } catch (DateTimeException e) {
            return Optional.empty(); // month=13 and the like
        }
    }

    /**
     * Reads {@code 2018-12-25 07:10:43} or {@code 2018-12-25T07:10:43} (in {@code zone}, like camera times without
     * an offset), the same with an offset or {@code Z}, EXIF style {@code 2018:12:25 07:10:43}, or Unix seconds.
     */
    static Optional<Instant> parse(String value, ZoneId zone) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String v = value.strip();
        try {
            if (EPOCH_SECONDS.matcher(v).matches()) {
                BigDecimal seconds = new BigDecimal(v);
                return Optional.of(Instant.ofEpochSecond(seconds.longValue(),
                        seconds.remainder(BigDecimal.ONE).movePointRight(9).intValue()));
            }
            Matcher exif = EXIF_STYLE.matcher(v);
            if (exif.matches()) {
                v = exif.group(1) + "-" + exif.group(2) + "-" + exif.group(3) + exif.group(4);
            }
            v = v.replaceFirst("^(\\d{4}-\\d{2}-\\d{2}) ", "$1T");
            try {
                return Optional.of(OffsetDateTime.parse(v).toInstant());
            } catch (DateTimeException noOffset) {
                return Optional.of(LocalDateTime.parse(v).atZone(zone).toInstant());
            }
        } catch (DateTimeException | ArithmeticException | NumberFormatException e) {
            return Optional.empty();
        }
    }
}
