package com.narvalo.photoservice.scanning;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which JSON file of a Google Takeout belongs to which photo or video. {@code IMG_1.jpg} has
 * {@code IMG_1.jpg.supplemental-metadata.json}, in older exports {@code IMG_1.jpg.json}, but:
 * <ul>
 * <li>long names are cut off anywhere, also within "supplemental-metadata" or the photo's own name;</li>
 * <li>the number of {@code IMG_1(2).jpg} goes to the end: {@code IMG_1.jpg.supplemental-metadata(2).json};</li>
 * <li>{@code IMG_1-edited.jpg} and the video of a motion photo ({@code IMG_1.mp4} beside {@code IMG_1.heic}) have
 * none, so they get the original's.</li>
 * </ul>
 */
final class TakeoutNames {

    private static final String SUFFIX = ".supplemental-metadata";
    /** Names at least this long may have been cut off (Google's limit is 46 or 47 characters). */
    private static final int LONG = 45;
    private static final int SHORTEST_CUT = 40;
    private static final Pattern NUMBERED = Pattern.compile("(.*)(\\(\\d+\\))(\\.[^.]*)?");
    /** "-edited" in the language of the account; cut off at the end of long names. */
    private static final Pattern EDITED = Pattern.compile("(.+)-(?:edited|bearbeitet|modifié|modificato|editado"
            + "|editada|ha editado|bewerkt|redigerad|redigeret|redigert|edytowane|upraveno|muokattu|編集済み)"
            + "(\\(\\d+\\))?(\\.[^.]*)?");
    private static final Pattern EDITED_CUT = Pattern.compile("(.{40,})-(?:e|ed|edi|edit|edite)(\\(\\d+\\))?(\\.[^.]*)?");
    /** "Photos from 2015", in any language. */
    private static final Pattern YEAR_FOLDER = Pattern.compile("(?:.*/)?takeout/.*\\D((?:18|19|20)\\d{2})/[^/]+");
    private static final Set<String> VIDEOS = Set.of(".mp4", ".mov", ".mp", ".mv", ".m4v");
    private static final List<String> STILLS = List.of(".heic", ".jpg", ".jpeg", ".heif", ".png", ".dng");

    private TakeoutNames() {}

    /**
     * Names (lower case, without ".json") the file's JSON can have: groups to try one after the other, each with the
     * likeliest first.
     */
    static List<List<String>> candidates(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        Set<String> photos = new LinkedHashSet<>(List.of(name));
        String original = original(name);
        photos.add(original);
        int dot = original.lastIndexOf('.');
        if (dot > 0 && (!original.equals(name) || VIDEOS.contains(original.substring(dot)))) {
            STILLS.forEach(still -> photos.add(original.substring(0, dot) + still));
        }
        List<List<String>> result = new ArrayList<>();
        photos.forEach(photo -> result.add(namesFor(photo)));
        return result;
    }

    /** The folder a file is in, the same for all parts of an export wherever they were unpacked. */
    static String folder(String path) {
        String lower = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        String folder = lower.substring(0, Math.max(0, lower.lastIndexOf('/')));
        int takeout = ("/" + folder + "/").lastIndexOf("/takeout/");
        return takeout < 0 ? folder : folder.substring(Math.min(folder.length(), takeout + "takeout/".length()));
    }

    /**
     * The start of the year Google filed a photo under, for one without a JSON file, if {@code fileDate} is of another
     * year: that is when the export was made or unpacked.
     */
    static Optional<Instant> year(String path, Instant fileDate) {
        Matcher m = YEAR_FOLDER.matcher(path.replace('\\', '/').toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            return Optional.empty();
        }
        int year = Integer.parseInt(m.group(1));
        return fileDate != null && fileDate.atZone(ZoneOffset.UTC).getYear() == year ? Optional.empty()
                : Optional.of(LocalDate.of(year, 1, 1).atTime(12, 0).toInstant(ZoneOffset.UTC));
    }

    /** A JSON file's name as candidates are written. */
    static String jsonName(String path) {
        String name = path.substring(path.replace('\\', '/').lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return name.endsWith(".json") ? name.substring(0, name.length() - ".json".length()) : name;
    }

    private static String original(String name) {
        for (Pattern pattern : List.of(EDITED, EDITED_CUT)) {
            Matcher m = pattern.matcher(name);
            if (m.matches()) {
                return m.group(1) + orEmpty(m.group(2)) + orEmpty(m.group(3));
            }
        }
        return name;
    }

    private static List<String> namesFor(String photo) {
        Set<String> names = new LinkedHashSet<>();
        Matcher numbered = NUMBERED.matcher(photo);
        if (numbered.matches()) {
            addCuts(names, numbered.group(1) + orEmpty(numbered.group(3)), numbered.group(2));
        }
        addCuts(names, photo, "");
        return List.copyOf(names);
    }

    private static void addCuts(Set<String> names, String photo, String number) {
        String full = photo + SUFFIX;
        int shortest = photo.length() >= LONG ? SHORTEST_CUT : photo.length();
        for (int length = full.length(); length >= shortest; length--) {
            names.add(full.substring(0, length) + number);
        }
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
