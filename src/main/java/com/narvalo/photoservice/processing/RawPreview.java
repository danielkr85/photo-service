package com.narvalo.photoservice.processing;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the JPEG that cameras embed in their RAW files (DNG, CR2, CR3, NEF, ARW...). Rather than parse every
 * maker's container, it looks for JPEG start markers and takes the largest picture that really decodes. The sensor
 * data itself is never developed.
 */
public final class RawPreview {

    private static final int MAX_CANDIDATES = 200;

    private RawPreview() {}

    private record Candidate(long offset, long pixels) { }

    /** Writes the largest embedded JPEG to {@code target}. */
    public static Path extract(Path raw, Path target) throws IOException, UnsupportedMediaException {
        try (FileChannel channel = FileChannel.open(raw)) {
            List<Candidate> candidates = new ArrayList<>();
            for (long offset : startMarkers(raw)) {
                long pixels = pixels(channel, offset);
                if (pixels > 0) {
                    candidates.add(new Candidate(offset, pixels));
                }
            }
            candidates.sort(Comparator.comparingLong(Candidate::pixels).reversed());
            for (Candidate candidate : candidates) {
                // Up to the end of the file: decoders stop at the JPEG's own end marker.
                Files.copy(from(channel, candidate.offset()), target, StandardCopyOption.REPLACE_EXISTING);
                if (decodes(target)) {
                    return target;
                }
            }
        }
        throw new UnsupportedMediaException("This RAW file has no embedded preview to show");
    }

    /** Offsets of every FF D8 FF. */
    private static List<Long> startMarkers(Path file) throws IOException {
        List<Long> offsets = new ArrayList<>();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file), 1 << 16)) {
            int previous = -1;
            int beforePrevious = -1;
            long position = 0;
            for (int b = in.read(); b >= 0 && offsets.size() < MAX_CANDIDATES; b = in.read(), position++) {
                if (b == 0xff && previous == 0xd8 && beforePrevious == 0xff) {
                    offsets.add(position - 2);
                }
                beforePrevious = previous;
                previous = b;
            }
        }
        return offsets;
    }

    /** Pixel count of the JPEG starting there, or 0 if it isn't one (chance bytes, lossless sensor data). */
    private static long pixels(FileChannel channel, long offset) {
        try (ImageInputStream in = ImageIO.createImageInputStream(from(channel, offset))) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("jpeg").next();
            try {
                reader.setInput(in);
                return (long) reader.getWidth(0) * reader.getHeight(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static boolean decodes(Path file) {
        try {
            return ImageIO.read(file.toFile()) != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static InputStream from(FileChannel channel, long offset) throws IOException {
        channel.position(offset);
        return Channels.newInputStream(channel);
    }
}
