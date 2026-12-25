package com.narvalo.photoservice.scanning;

import org.springframework.web.util.HtmlUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.Optional;

/**
 * What a Google Takeout JSON file says about the photo or video it lies beside. {@code trashed}: it was in Google's
 * trash; {@code locked}: in the Locked Folder.
 */
public record TakeoutSidecar(Instant takenAt, Double latitude, Double longitude, String description,
        boolean trashed, boolean locked) {

    /** Larger JSON files are something else; the real ones are a few kB. */
    public static final int MAX_LENGTH = 100_000;
    private static final int MAX_DESCRIPTION = 4000;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Whether a file could be one, by its name. */
    public static boolean named(String path) {
        return path.regionMatches(true, path.length() - 5, ".json", 0, 5);
    }

    /** Empty if it is some other JSON (such as an album's own metadata.json) or not JSON at all. */
    public static Optional<TakeoutSidecar> parse(String json) {
        try {
            JsonNode root = JSON.readTree(json);
            JsonNode seconds = root.path("photoTakenTime").path("timestamp");
            if (seconds.isMissingNode()) {
                return Optional.empty();
            }
            Location location = location(root.path("geoData"));
            if (location == null) {
                location = location(root.path("geoDataExif"));
            }
            return Optional.of(new TakeoutSidecar(instant(seconds.asString("")),
                    location != null ? location.latitude() : null, location != null ? location.longitude() : null,
                    text(root.path("description")), root.path("trashed").asBoolean(false),
                    root.path("inLockedFolder").asBoolean(false)));
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    private record Location(double latitude, double longitude) { }

    /** Google writes 0, 0 for "unknown". */
    private static Location location(JsonNode geo) {
        double latitude = geo.path("latitude").asDouble(0);
        double longitude = geo.path("longitude").asDouble(0);
        boolean known = (latitude != 0 || longitude != 0) && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
        return known ? new Location(latitude, longitude) : null;
    }

    private static Instant instant(String seconds) {
        try {
            return Instant.ofEpochSecond(Long.parseLong(seconds.strip()));
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
    }

    /** Takeout writes some characters as HTML ({@code &#39;}). */
    private static String text(JsonNode node) {
        String value = HtmlUtils.htmlUnescape(node.asString("")).replace("\u0000", "").strip();
        if (value.isEmpty()) {
            return null;
        }
        return value.length() > MAX_DESCRIPTION ? value.substring(0, MAX_DESCRIPTION) : value;
    }
}
