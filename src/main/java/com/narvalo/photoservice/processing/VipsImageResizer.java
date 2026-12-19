package com.narvalo.photoservice.processing;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * {@link ImageResizer} on the libvips command-line tools ({@code vipsthumbnail}, {@code vipsheader}), installed in
 * the Docker image. Handles HEIC/HEIF (libheif), JPEG, PNG, WebP, GIF and TIFF; writes WebP. vipsthumbnail rotates
 * upright by itself, so {@code orientation} is not needed here.
 */
@Slf4j
public class VipsImageResizer implements ImageResizer {

    private static final Duration TIMEOUT = Duration.ofMinutes(2);

    /** True if the vips tools can be run on this machine. */
    public static boolean available() {
        try {
            return run(List.of("vipsthumbnail", "--vips-version"), Duration.ofSeconds(10)).exitCode == 0;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public Resized resize(Path source, String mimeType, Path target, int maxEdge, int orientation) throws Exception {
        Path output = target.resolveSibling(target.getFileName() + ".webp");
        // "NxN>" fits the image in the box and never enlarges; Q=82 is visually lossless for previews; strip drops
        // EXIF/XMP (and GPS) from the output.
        Result result = run(List.of("vipsthumbnail", source.toString(), "--size", maxEdge + "x" + maxEdge + ">",
                "-o", output + "[Q=82,strip]"), TIMEOUT);
        if (result.exitCode != 0 || !Files.exists(output)) {
            String message = result.output.isBlank() ? "vipsthumbnail failed" : result.output.strip();
            if (message.contains("is not a known file format") || message.contains("unsupported")) {
                throw new UnsupportedMediaException("This file format can't be read: " + abbreviate(message));
            }
            throw new IOException(abbreviate(message));
        }
        Dimensions size = dimensions(output, "image/webp");
        return new Resized(output, "image/webp", size.width(), size.height());
    }

    @Override
    public Dimensions dimensions(Path source, String mimeType) throws Exception {
        return new Dimensions(header(source, "width"), header(source, "height"));
    }

    @Override
    public String name() {
        return "libvips";
    }

    private static int header(Path file, String field) throws Exception {
        Result result = run(List.of("vipsheader", "-f", field, file.toString()), Duration.ofSeconds(30));
        if (result.exitCode != 0) {
            throw new UnsupportedMediaException("This file format can't be read: " + abbreviate(result.output));
        }
        return Integer.parseInt(result.output.strip());
    }

    private static Result run(List<String> command, Duration timeout) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output;
        try (var in = process.getInputStream()) {
            output = in.readAllBytes(); // small: vips prints only errors and header fields
        }
        if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException(command.getFirst() + " timed out");
        }
        return new Result(process.exitValue(), new String(output, StandardCharsets.UTF_8));
    }

    private static String abbreviate(String text) {
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() > 300 ? oneLine.substring(0, 300) + "…" : oneLine;
    }

    private record Result(int exitCode, String output) { }
}
