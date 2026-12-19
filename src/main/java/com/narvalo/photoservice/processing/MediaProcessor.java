package com.narvalo.photoservice.processing;

import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Runs one claimed job: download the original, verify its checksum, read metadata, build derivatives, upload them
 * and record the result. Holds no transaction while doing I/O.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MediaProcessor {

    private final JobService jobService;
    private final ObjectStorage storage;
    private final ImageResizer resizer;
    private final ProcessingProperties properties;

    public void run(long jobId) {
        JobService.WorkItem item;
        try {
            item = jobService.start(jobId).orElse(null);
        } catch (RuntimeException e) {
            log.error("Could not start job {}", jobId, e);
            return; // stays RUNNING; reclaimed when its lock expires
        }
        if (item == null) {
            return;
        }
        Path dir = properties.workDir().resolve("job-" + jobId);
        try {
            Files.createDirectories(dir);
            process(item, dir);
        } catch (UnsupportedMediaException | ChecksumMismatchException e) {
            jobService.fail(jobId, e.getMessage(), false);
        } catch (Exception e) {
            log.debug("Job {} failed", jobId, e);
            jobService.fail(jobId, e.getClass().getSimpleName() + ": " + e.getMessage(), true);
        } finally {
            deleteRecursively(dir);
        }
    }

    private void process(JobService.WorkItem item, Path dir) throws Exception {
        if (item.type() != MediaType.PHOTO) {
            throw new UnsupportedMediaException("Video processing is not available yet");
        }
        Path original = dir.resolve("original");
        storage.download(item.originalKey(), original);
        verify(original, item);

        PhotoMetadata metadata = MetadataReader.read(original, properties.defaultZone());
        ImageResizer.Dimensions stored = resizer.dimensions(original, item.mimeType());
        int width = metadata.swapsDimensions() ? stored.height() : stored.width();
        int height = metadata.swapsDimensions() ? stored.width() : stored.height();

        List<JobService.GeneratedDerivative> derivatives = new ArrayList<>();
        derivatives.add(derive(item, original, dir, DerivativeKind.THUMB, properties.thumbSize(), metadata));
        derivatives.add(derive(item, original, dir, DerivativeKind.PREVIEW, properties.previewSize(), metadata));
        jobService.finish(item.jobId(), item.mediaId(), metadata, width, height, derivatives);
    }

    private JobService.GeneratedDerivative derive(JobService.WorkItem item, Path original, Path dir,
            DerivativeKind kind, int maxEdge, PhotoMetadata metadata) throws Exception {
        String name = kind.name().toLowerCase();
        ImageResizer.Resized resized = resizer.resize(original, item.mimeType(), dir.resolve(name), maxEdge,
                metadata.orientation());
        String extension = resized.mimeType().equals("image/webp") ? "webp" : "jpg";
        String key = "derivatives/" + item.mediaId() + "/" + name + "." + extension;
        storage.upload(key, resized.file(), resized.mimeType());
        return new JobService.GeneratedDerivative(kind, key, resized.mimeType(), resized.width(), resized.height(),
                Files.size(resized.file()));
    }

    /** The bytes in the bucket must be the file the browser hashed before uploading. */
    private static void verify(Path file, JobService.WorkItem item) throws Exception {
        if (Files.size(file) != item.sizeBytes()) {
            throw new ChecksumMismatchException("The uploaded file is incomplete");
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) {
                digest.update(buffer, 0, n);
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(item.sha256())) {
            throw new ChecksumMismatchException("The uploaded file doesn't match its checksum");
        }
    }

    private static void deleteRecursively(Path dir) {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            log.warn("Could not clean up {}", dir);
        }
    }

    /** Permanent: re-processing the same bytes gives the same answer. */
    static class ChecksumMismatchException extends Exception {
        ChecksumMismatchException(String message) {
            super(message);
        }
    }
}
