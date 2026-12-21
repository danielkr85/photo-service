package com.narvalo.photoservice.processing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Generates small test clips with ffmpeg (tests using it are skipped where ffmpeg isn't installed). */
public final class TestVideos {

    private TestVideos() {}

    public static boolean ffmpegAvailable() {
        return ExternalCommand.available(List.of("ffmpeg", "-version"))
                && ExternalCommand.available(List.of("ffprobe", "-version"));
    }

    /** A 2-second 320×240 test pattern with a tone; {@code codecArgs} picks the encoding, e.g. H.264 or HEVC. */
    public static Path make(Path out, List<String> codecArgs, String... metadata) throws Exception {
        List<String> command = new ArrayList<>(List.of("ffmpeg", "-v", "error", "-y",
                "-f", "lavfi", "-i", "testsrc=size=320x240:rate=15:duration=2",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=2"));
        command.addAll(codecArgs);
        for (String m : metadata) {
            command.addAll(List.of("-metadata", m));
        }
        command.add(out.toString());
        ExternalCommand.Result result = ExternalCommand.run(command, Duration.ofMinutes(2));
        if (!result.ok() || !Files.exists(out)) {
            throw new IllegalStateException("ffmpeg failed: " + result.summary());
        }
        return out;
    }

    public static List<String> h264() {
        return List.of("-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest");
    }

    public static List<String> hevc() {
        return List.of("-c:v", "libx265", "-x265-params", "log-level=error", "-tag:v", "hvc1", "-c:a", "aac",
                "-shortest");
    }
}
