package com.narvalo.photoservice.processing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What happened during one attempt at a job: time spent per stage, bytes moved to and from the bucket, and warnings
 * worth keeping. Stages may repeat (resize, upload, resize, upload); their times add up. When the attempt fails,
 * {@link #stage()} says where. Used by one thread at a time.
 */
public final class JobTrace {

    /** The steps of processing, in the order they usually happen. */
    public enum Stage {
        COPY, DOWNLOAD, VERIFY, METADATA, RAW_PREVIEW, PROBE, POSTER, RESIZE, TRANSCODE, CLIP, UPLOAD, SAVE;

        String label() {
            return name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }
    }

    private static final int MAX_NOTES = 20;

    private final Instant startedAt;
    private final long startNanos = System.nanoTime();
    private final Map<Stage, Long> millis = new EnumMap<>(Stage.class);
    private final List<String> notes = new ArrayList<>();
    private Stage stage;
    private long stageStart;
    private long bytesDownloaded;
    private long bytesUploaded;

    public JobTrace(Instant startedAt) {
        this.startedAt = startedAt;
    }

    /** Ends the current stage (if any) and starts {@code next}. */
    public void begin(Stage next) {
        endStage();
        stage = next;
        stageStart = System.nanoTime();
    }

    /** Ends the current stage; {@link #stage()} still names it. */
    public void endStage() {
        if (stage != null && stageStart != 0) {
            millis.merge(stage, (System.nanoTime() - stageStart) / 1_000_000, Long::sum);
            stageStart = 0;
        }
    }

    /** The stage running now, or the last one: where a failure happened. */
    public Stage stage() {
        return stage;
    }

    public void downloaded(long bytes) {
        bytesDownloaded += bytes;
    }

    public void uploaded(long bytes) {
        bytesUploaded += bytes;
    }

    /** A warning that didn't stop the job (a tool complaining about a harmless oddity in the file). */
    public void note(String note) {
        if (notes.size() < MAX_NOTES) {
            notes.add(note);
        }
    }

    public Instant startedAt() {
        return startedAt;
    }

    public long totalMillis() {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    public long bytesDownloaded() {
        return bytesDownloaded;
    }

    public long bytesUploaded() {
        return bytesUploaded;
    }

    public List<String> notes() {
        return List.copyOf(notes);
    }

    /** Milliseconds per stage, keyed by lower-case stage name, in stage order. */
    public Map<String, Long> timings() {
        Map<String, Long> result = new LinkedHashMap<>();
        millis.forEach((s, ms) -> result.put(s.name().toLowerCase(Locale.ROOT), ms));
        return result;
    }

    /** "download 1.2 s, resize 12.0 s", for the log. */
    public String summary() {
        return millis.entrySet().stream()
                .map(e -> e.getKey().label() + " " + seconds(e.getValue()))
                .collect(Collectors.joining(", "));
    }

    public static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f s", millis / 1000.0);
    }
}
