package com.narvalo.photoservice.processing;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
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
            String message = result.output().isBlank() ? "vipsthumbnail failed" : result.summary();
            if (message.contains("is not a known file format") || message.contains("unsupported")) {
                throw new UnsupportedMediaException("This file format can't be read: " + message);
            }
            throw new IOException(message);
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
        ExternalCommand.Result result = ExternalCommand.run(List.of("vipsheader", "-f", field, file.toString()),
                Duration.ofSeconds(30));
        if (!result.ok()) {
            throw new UnsupportedMediaException("This file format can't be read: " + result.summary());
        }
        return Integer.parseInt(result.output().strip());
    }

}
