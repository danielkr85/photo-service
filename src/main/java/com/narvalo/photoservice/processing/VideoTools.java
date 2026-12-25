package com.narvalo.photoservice.processing;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Video metadata (ffprobe), poster frames and browser-playable copies (ffmpeg). */
@Slf4j
public class VideoTools {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** ISO 6709 as written by phones: "+40.6892-074.0445+010.000/". */
    private static final Pattern ISO6709 = Pattern.compile("^([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)");
    /** Longest edge of playback copies. */
    private static final int PLAYBACK_MAX_EDGE = 1920;
    static final int CLIP_FRAMES = 32;
    static final int CLIP_FPS = 8;
    static final int CLIP_EDGE = 240;

    private final String ffmpeg;
    private final String ffprobe;
    private final boolean available;

    public VideoTools(String ffmpeg, String ffprobe) {
        this.ffmpeg = ffmpeg;
        this.ffprobe = ffprobe;
        this.available = ExternalCommand.available(List.of(ffmpeg, "-version"))
                && ExternalCommand.available(List.of(ffprobe, "-version"));
        log.info(available ? "Video processing with {} and {}" : "Video processing unavailable: {} / {} not found",
                ffmpeg, ffprobe);
    }

    public boolean available() {
        return available;
    }

    public VideoInfo probe(Path file) throws Exception {
        return probe(file, note -> { });
    }

    /**
     * Reads the video's streams and tags. ffprobe often warns about harmless oddities (a missing chapter track, an
     * unknown atom) while reading the file fine: those go to {@code notes}, not into a failure.
     */
    public VideoInfo probe(Path file, Consumer<String> notes) throws Exception {
        requireAvailable();
        ExternalCommand.Result result = ExternalCommand.run(List.of(ffprobe, "-v", "error", "-print_format", "json",
                "-show_format", "-show_streams", file.toString()), Duration.ofMinutes(2));
        return probeResult(result, notes);
    }

    static VideoInfo probeResult(ExternalCommand.Result result, Consumer<String> notes)
            throws UnsupportedMediaException {
        if (!result.ok()) {
            throw new UnsupportedMediaException("This video can't be read: " + result.summary(), result.detail());
        }
        if (!result.errors().isBlank()) {
            notes.accept("ffprobe: " + result.summary());
        }
        JsonNode root;
        try {
            root = JSON.readTree(result.output());
        } catch (Exception e) {
            throw new UnsupportedMediaException("This video can't be read",
                    "ffprobe's output isn't valid JSON (" + e.getMessage() + ")\n" + result.detail());
        }
        return parse(root);
    }

    static VideoInfo parse(JsonNode root) throws UnsupportedMediaException {
        JsonNode video = null;
        JsonNode audio = null;
        for (JsonNode stream : root.path("streams")) {
            String type = stream.path("codec_type").asString("");
            // Cover art in some files is a "video" stream with attached_pic; skip it.
            if (type.equals("video") && video == null && stream.path("disposition").path("attached_pic").asInt(0) == 0) {
                video = stream;
            } else if (type.equals("audio") && audio == null) {
                audio = stream;
            }
        }
        if (video == null) {
            throw new UnsupportedMediaException("This file has no video track");
        }
        JsonNode format = root.path("format");
        JsonNode tags = format.path("tags");

        Integer width = positive(video.path("width").asInt(0));
        Integer height = positive(video.path("height").asInt(0));
        int rotation = rotation(video);
        if (Math.abs(rotation) % 180 == 90 && width != null && height != null) {
            Integer swap = width;
            width = height;
            height = swap;
        }
        Double seconds = decimal(format.path("duration").asString(""));
        if (seconds == null) {
            seconds = decimal(video.path("duration").asString(""));
        }
        Double[] location = location(firstText(tags, "com.apple.quicktime.location.ISO6709", "location"));
        return new VideoInfo(
                format.path("format_name").asString(null),
                text(video.path("codec_name").asString(null)),
                text(video.path("pix_fmt").asString(null)),
                audio != null ? text(audio.path("codec_name").asString(null)) : null,
                width,
                height,
                seconds != null ? Math.round(seconds * 1000) : null,
                takenAt(tags, video.path("tags")),
                location[0],
                location[1],
                text(firstText(tags, "com.apple.quicktime.make", "make")),
                text(firstText(tags, "com.apple.quicktime.model", "model")));
    }

    /** One upright frame as JPEG, about a second in (or the middle of very short clips). */
    public Path poster(Path video, VideoInfo info, Path dir) throws Exception {
        requireAvailable();
        Path out = dir.resolve("poster.jpg");
        double at = info.durationMs() != null ? Math.min(1.0, info.durationMs() / 2000.0) : 0;
        ExternalCommand.Result result = ExternalCommand.run(List.of(ffmpeg, "-v", "error", "-y",
                "-ss", String.format(Locale.ROOT, "%.3f", at), "-i", video.toString(),
                "-frames:v", "1", "-q:v", "2", out.toString()), Duration.ofMinutes(2));
        if (!result.ok() || !Files.exists(out) || Files.size(out) == 0) {
            throw new ToolFailedException("Could not extract a frame: " + result.summary(), result.detail());
        }
        return out;
    }

    /**
     * A silent time-lapse of the whole video for the grid's hover preview: {@value #CLIP_FRAMES} frames spread
     * evenly over it, played at {@value #CLIP_FPS} fps, short side {@value #CLIP_EDGE} px, H.264 (a few hundred KB
     * at most). Long videos are sampled from keyframes only, so the whole file isn't decoded.
     */
    public Path hoverClip(Path video, VideoInfo info, Path dir) throws Exception {
        requireAvailable();
        Path out = dir.resolve("clip.mp4");
        double seconds = info.durationMs() != null ? info.durationMs() / 1000.0 : 0;
        // Source frames per second to keep: CLIP_FRAMES over the whole video (never more than the clip's own rate).
        double rate = seconds > 0 ? Math.min(CLIP_FPS, CLIP_FRAMES / seconds) : CLIP_FPS;
        String filter = String.format(Locale.ROOT,
                "fps=%.5f,setpts=N/%d/TB,scale='if(gt(iw,ih),-2,%3$d)':'if(gt(iw,ih),%3$d,-2)'", rate, CLIP_FPS,
                CLIP_EDGE);
        List<String> command = new ArrayList<>(List.of(ffmpeg, "-v", "error", "-y"));
        if (seconds > 4.0 * CLIP_FRAMES / CLIP_FPS) {
            command.addAll(List.of("-skip_frame", "nokey"));
        }
        command.addAll(List.of("-i", video.toString(), "-map", "0:v:0", "-an", "-vf", filter,
                "-frames:v", String.valueOf(CLIP_FRAMES), "-r", String.valueOf(CLIP_FPS), "-c:v", "libx264",
                "-preset", "veryfast", "-crf", "30", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                "-map_metadata", "-1", out.toString()));
        ExternalCommand.Result result = ExternalCommand.run(command, Duration.ofMinutes(10));
        if (!result.ok() || !Files.exists(out) || Files.size(out) == 0) {
            throw new ToolFailedException("Could not make the hover preview: " + result.summary(), result.detail());
        }
        return out;
    }

    /**
     * An H.264/AAC MP4 (at most 1920 px, fast start) that every browser plays. Slow: allow several times the
     * clip's duration.
     */
    public Path playbackCopy(Path video, VideoInfo info, Path dir) throws Exception {
        requireAvailable();
        Path out = dir.resolve("playback.mp4");
        String scale = "scale='if(gt(iw,ih),min(%1$d,iw),-2)':'if(gt(iw,ih),-2,min(%1$d,ih))'"
                .formatted(PLAYBACK_MAX_EDGE);
        List<String> command = new ArrayList<>(List.of(ffmpeg, "-v", "error", "-y", "-i", video.toString(),
                "-map", "0:v:0", "-map", "0:a:0?", "-vf", scale, "-c:v", "libx264", "-preset", "veryfast",
                "-crf", "23", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart",
                "-map_metadata", "-1", out.toString()));
        long durationMinutes = info.durationMs() != null ? info.durationMs() / 60_000 : 0;
        Duration timeout = Duration.ofMinutes(Math.max(15, durationMinutes * 6));
        ExternalCommand.Result result = ExternalCommand.run(command, timeout);
        if (!result.ok() || !Files.exists(out) || Files.size(out) == 0) {
            throw new ToolFailedException("Could not convert the video: " + result.summary(), result.detail());
        }
        return out;
    }

    /**
     * The same picture and sound in a new MP4 without the original's metadata (location, camera, extra data tracks).
     * Nothing is re-encoded, so it is quick and lossless; only for videos that are already browser-safe.
     */
    public Path cleanCopy(Path video, Path dir) throws Exception {
        requireAvailable();
        Path out = dir.resolve("playback.mp4");
        ExternalCommand.Result result = ExternalCommand.run(List.of(ffmpeg, "-v", "error", "-y", "-i",
                video.toString(), "-map", "0:v:0", "-map", "0:a:0?", "-c", "copy", "-map_metadata", "-1",
                "-map_chapters", "-1", "-movflags", "+faststart", out.toString()), Duration.ofMinutes(15));
        if (!result.ok() || !Files.exists(out) || Files.size(out) == 0) {
            throw new ToolFailedException("Could not copy the video: " + result.summary(), result.detail());
        }
        return out;
    }

    private void requireAvailable() throws UnsupportedMediaException {
        if (!available) {
            throw new UnsupportedMediaException("Video processing needs ffmpeg, which isn't installed here");
        }
    }

    private static int rotation(JsonNode video) {
        for (JsonNode side : video.path("side_data_list")) {
            if (side.has("rotation")) {
                return side.path("rotation").asInt(0);
            }
        }
        String rotate = video.path("tags").path("rotate").asString("");
        try {
            return rotate.isEmpty() ? 0 : Integer.parseInt(rotate.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Apple's creationdate carries the local offset; creation_time is UTC (or the camera's clock misread as UTC). */
    private static Instant takenAt(JsonNode formatTags, JsonNode videoTags) {
        for (String value : new String[] {
                formatTags.path("com.apple.quicktime.creationdate").asString(""),
                formatTags.path("creation_time").asString(""),
                videoTags.path("creation_time").asString("")}) {
            if (value.isBlank()) {
                continue;
            }
            try {
                Instant instant = OffsetDateTime.parse(value.strip().replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2"))
                        .toInstant();
                // Cameras without a clock write 1904-01-01 or 1970-01-01.
                if (instant.isAfter(Instant.parse("1971-01-01T00:00:00Z"))) {
                    return instant;
                }
            } catch (DateTimeParseException ignored) {
                // try the next one
            }
        }
        return null;
    }

    static Double[] location(String iso6709) {
        if (iso6709 == null) {
            return new Double[] {null, null};
        }
        Matcher m = ISO6709.matcher(iso6709.strip());
        if (!m.find()) {
            return new Double[] {null, null};
        }
        double lat = Double.parseDouble(m.group(1));
        double lon = Double.parseDouble(m.group(2));
        if (Math.abs(lat) > 90 || Math.abs(lon) > 180 || (lat == 0 && lon == 0)) {
            return new Double[] {null, null};
        }
        return new Double[] {lat, lon};
    }

    private static String firstText(JsonNode tags, String... names) {
        for (String name : names) {
            String value = tags.path(name).asString("");
            if (!value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String text(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() > 50 ? stripped.substring(0, 50) : stripped;
    }

    private static Integer positive(int value) {
        return value > 0 ? value : null;
    }

    private static Double decimal(String value) {
        try {
            double d = Double.parseDouble(value);
            return Double.isFinite(d) && d > 0 ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
