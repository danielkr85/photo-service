package com.narvalo.photoservice.processing;

import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.JobKind;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.service.MediaFormats;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Runs one claimed job. IMPORT jobs first copy a scan item into the bucket (from the import folder or another S3
 * location) and check it is still the file the scan hashed; then every job downloads the original, verifies its
 * checksum, reads metadata and builds derivatives (photos: thumbnail and preview; videos: the same from a poster
 * frame, plus an H.264 copy when browsers can't play the original). Holds no transaction while doing I/O.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MediaProcessor {

    private static final ImageResizer RAW_RESIZER = new JavaImageResizer();

    private final JobService jobService;
    private final ObjectStorage storage;
    private final ImageResizer resizer;
    private final VideoTools videoTools;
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
            Path original = dir.resolve("original");
            if (item.kind() == JobKind.IMPORT && item.status() == MediaStatus.IMPORTING) {
                importOriginal(item, original);
                jobService.imported(item.mediaId());
            } else {
                storage.download(item.originalKey(), original);
                verify(original, item);
            }
            process(item, original, dir);
        } catch (UnsupportedMediaException | ChecksumMismatchException | IllegalArgumentException e) {
            jobService.fail(jobId, e.getMessage(), false).ifPresent(this::deleteQuietly);
        } catch (Exception e) {
            log.debug("Job {} failed", jobId, e);
            jobService.fail(jobId, e.getClass().getSimpleName() + ": " + e.getMessage(), true)
                    .ifPresent(this::deleteQuietly);
        } finally {
            deleteRecursively(dir);
        }
    }

    /**
     * Puts the scan item's bytes at the media's original key and leaves a verified local copy in {@code target}.
     * Sources are only read, never changed.
     */
    private void importOriginal(JobService.WorkItem item, Path target) throws Exception {
        JobService.ImportSource source = jobService.importSource(item.scanItemId());
        if (source.source() == ScanSource.LOCAL) {
            Path file = ImportPaths.resolve(properties.importRoot(), source.root(), source.path());
            if (!Files.isRegularFile(file)) {
                throw new UnsupportedMediaException("The file is no longer in the import folder");
            }
            try (InputStream in = Files.newInputStream(file); OutputStream out = Files.newOutputStream(target)) {
                requireSame(Hashing.sha256(in, out), item);
            }
            storage.upload(item.originalKey(), target, item.mimeType());
        } else if (source.source() == ScanSource.S3) {
            storage.copyFrom(source.bucket(), source.path(), item.originalKey(), item.mimeType());
            storage.download(item.originalKey(), target);
            try {
                verify(target, item);
            } catch (ChecksumMismatchException e) {
                storage.delete(item.originalKey());
                throw e;
            }
        } else {
            throw new IllegalArgumentException("Browser scans are imported by uploading from the browser");
        }
    }

    private void process(JobService.WorkItem item, Path original, Path dir) throws Exception {
        if (item.type() == MediaType.VIDEO) {
            processVideo(item, original, dir);
            return;
        }
        PhotoMetadata metadata = MetadataReader.read(original, properties.defaultZone());
        // RAW files are shown through the JPEG the camera embedded. ImageIO always reads that one, and unlike
        // vipsthumbnail it applies the orientation we pass (the embedded JPEG often doesn't carry it itself).
        boolean raw = MediaFormats.isRaw(item.mimeType());
        Path picture = raw ? RawPreview.extract(original, dir.resolve("embedded.jpg")) : original;
        String mimeType = raw ? "image/jpeg" : item.mimeType();
        ImageResizer pictureResizer = raw ? RAW_RESIZER : resizer;
        ImageResizer.Dimensions stored = pictureResizer.dimensions(picture, mimeType);
        int width = metadata.swapsDimensions() ? stored.height() : stored.width();
        int height = metadata.swapsDimensions() ? stored.width() : stored.height();

        List<JobService.GeneratedDerivative> derivatives = new ArrayList<>();
        ImageResizer.Resized thumb = pictureResizer.resize(picture, mimeType, dir.resolve("thumb"),
                properties.thumbSize(), metadata.orientation());
        derivatives.add(store(item, DerivativeKind.THUMB, thumb));
        derivatives.add(store(item, DerivativeKind.PREVIEW, pictureResizer.resize(picture, mimeType,
                dir.resolve("preview"), properties.previewSize(), metadata.orientation())));
        jobService.finish(item.jobId(), item.mediaId(),
                MediaFacts.photo(metadata, width, height, hash(pictureResizer, thumb)), derivatives);
    }

    /** Only used for the near-duplicate report, so a failure here never fails the photo. */
    private static Long hash(ImageResizer resizer, ImageResizer.Resized thumb) {
        try {
            return PerceptualHash.of(resizer.open(thumb.file()));
        } catch (Exception e) {
            log.warn("No perceptual hash: {}", e.getMessage());
            return null;
        }
    }

    private void processVideo(JobService.WorkItem item, Path original, Path dir) throws Exception {
        VideoInfo info = videoTools.probe(original);
        // ffmpeg applies the rotation itself, so the poster is already upright (orientation 1).
        Path poster = videoTools.poster(original, info, dir);
        List<JobService.GeneratedDerivative> derivatives = new ArrayList<>();
        derivatives.add(store(item, DerivativeKind.THUMB,
                resizer.resize(poster, "image/jpeg", dir.resolve("thumb"), properties.thumbSize(), 1)));
        derivatives.add(store(item, DerivativeKind.PREVIEW,
                resizer.resize(poster, "image/jpeg", dir.resolve("preview"), properties.previewSize(), 1)));
        if (!info.browserSafe(item.extension())) {
            Path playback = videoTools.playbackCopy(original, info, dir);
            VideoInfo copy = videoTools.probe(playback);
            String key = "derivatives/" + item.mediaId() + "/playback.mp4";
            storage.upload(key, playback, "video/mp4");
            derivatives.add(new JobService.GeneratedDerivative(DerivativeKind.PLAYBACK, key, "video/mp4",
                    orZero(copy.width()), orZero(copy.height()), Files.size(playback)));
        }
        MediaFacts facts = MediaFacts.video(info);
        if (facts.width() == null || facts.height() == null) {
            JobService.GeneratedDerivative preview = derivatives.get(1);
            facts = new MediaFacts(preview.width(), preview.height(), facts.durationMs(), facts.takenAt(),
                    facts.cameraMake(), facts.cameraModel(), null, null, null, null, null, facts.latitude(),
                    facts.longitude(), facts.videoCodec(), facts.audioCodec(), null);
        }
        jobService.finish(item.jobId(), item.mediaId(), facts, derivatives);
    }

    private JobService.GeneratedDerivative store(JobService.WorkItem item, DerivativeKind kind,
            ImageResizer.Resized resized) throws IOException {
        String name = kind.name().toLowerCase(Locale.ROOT);
        String extension = resized.mimeType().equals("image/webp") ? "webp" : "jpg";
        String key = "derivatives/" + item.mediaId() + "/" + name + "." + extension;
        storage.upload(key, resized.file(), resized.mimeType());
        return new JobService.GeneratedDerivative(kind, key, resized.mimeType(), resized.width(), resized.height(),
                Files.size(resized.file()));
    }

    /** The bytes in the bucket must be the file that was hashed before uploading (or when scanning). */
    private static void verify(Path file, JobService.WorkItem item) throws Exception {
        if (Files.size(file) != item.sizeBytes()) {
            throw new ChecksumMismatchException("The stored file is incomplete");
        }
        requireSame(Hashing.sha256(file), item);
    }

    private static void requireSame(String sha256, JobService.WorkItem item) throws ChecksumMismatchException {
        if (!sha256.equals(item.sha256())) {
            throw new ChecksumMismatchException(item.kind() == JobKind.IMPORT
                    ? "The file changed since it was scanned; scan again"
                    : "The uploaded file doesn't match its checksum");
        }
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Could not delete {} after a failed import", key);
        }
    }

    private static int orZero(Integer value) {
        return value != null ? value : 0;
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
