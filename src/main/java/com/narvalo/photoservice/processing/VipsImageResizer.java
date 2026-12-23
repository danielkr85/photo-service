package com.narvalo.photoservice.processing;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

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
        return ExternalCommand.available(List.of("vipsthumbnail", "--vips-version"));
    }

    @Override
    public Resized resize(Path source, String mimeType, Path target, int maxEdge, int orientation) throws Exception {
        Path output = target.resolveSibling(target.getFileName() + ".webp");
        // "NxN>" fits the image in the box and never enlarges; Q=82 is visually lossless for previews; strip drops
        // EXIF/XMP (and GPS) from the output.
        ExternalCommand.Result result = ExternalCommand.run(List.of("vipsthumbnail", source.toString(),
                "--size", maxEdge + "x" + maxEdge + ">", "-o", output + "[Q=82,strip]"), TIMEOUT);
        if (!result.ok() || !Files.exists(output)) {
            String message = result.summary().isBlank() ? "vipsthumbnail failed" : result.summary();
            if (message.contains("is not a known file format") || message.contains("unsupported")) {
                throw unreadable(source, result);
            }
            throw new ToolFailedException(message, result.detail());
        }
        Dimensions size = dimensions(output, "image/webp");
        return new Resized(output, "image/webp", size.width(), size.height());
    }

    @Override
    public Dimensions dimensions(Path source, String mimeType) throws Exception {
        return new Dimensions(header(source, "width"), header(source, "height"));
    }

    /** Thumbnails are WebP, which ImageIO can't read: go through a small PNG. */
    @Override
    public java.awt.image.BufferedImage open(Path thumbnail) throws Exception {
        Path png = thumbnail.resolveSibling("open-" + thumbnail.getFileName() + ".png");
        ExternalCommand.Result result = ExternalCommand.run(List.of("vipsthumbnail", thumbnail.toString(),
                "--size", "256x256>", "-o", png.toString()), TIMEOUT);
        java.awt.image.BufferedImage image = result.ok() && Files.exists(png)
                ? javax.imageio.ImageIO.read(png.toFile()) : null;
        if (image == null) {
            throw new ToolFailedException("Could not open " + thumbnail.getFileName() + ": " + result.summary(),
                    result.detail());
        }
        return image;
    }

    @Override
    public String name() {
        return "libvips";
    }

    private static int header(Path file, String field) throws Exception {
        ExternalCommand.Result result = ExternalCommand.run(List.of("vipsheader", "-f", field, file.toString()),
                Duration.ofSeconds(30));
        if (!result.ok()) {
            throw unreadable(file, result);
        }
        return number(result.output());
    }

    /** The value is on its own line, but slightly damaged files that vips can still read add warnings around it. */
    static int number(String output) {
        return output.lines()
                .map(String::strip)
                .filter(line -> line.matches("\\d+"))
                .mapToInt(Integer::parseInt)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unexpected vipsheader output: " + output));
    }

    /** vips' own words help only admins: they go to the log and the job's details, not to users. */
    private static UnsupportedMediaException unreadable(Path file, ExternalCommand.Result result) {
        log.warn("libvips can't read {}: {}", file.getFileName(), result.summary());
        return new UnsupportedMediaException("This file is damaged, or its format can't be read", result.detail());
    }

}
