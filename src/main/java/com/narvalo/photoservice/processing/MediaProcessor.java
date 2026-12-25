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
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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
    private final Clock clock;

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
        JobTrace trace = new JobTrace(clock.instant());
        Path dir = properties.workDir().resolve("job-" + jobId);
        try {
            Files.createDirectories(dir);
            Path original = dir.resolve("original");
            if (item.kind() == JobKind.CLIP) {
                trace.begin(JobTrace.Stage.DOWNLOAD);
                storage.download(item.originalKey(), original);
                trace.downloaded(Files.size(original));
                makeClipOnly(item, original, dir, trace);
                log.info("Made the hover preview of {} (job {}, media {}) in {}: {}", item.originalFilename(), jobId,
                        item.mediaId(), JobTrace.seconds(trace.totalMillis()), trace.summary());
                return;
            }
            if (item.kind() == JobKind.PLAYBACK) {
                trace.begin(JobTrace.Stage.DOWNLOAD);
                storage.download(item.originalKey(), original);
                trace.downloaded(Files.size(original));
                makePlaybackOnly(item, original, dir, trace);
                log.info("Made the album copy of {} (job {}, media {}) in {}: {}", item.originalFilename(), jobId,
                        item.mediaId(), JobTrace.seconds(trace.totalMillis()), trace.summary());
                return;
            }
            if (item.kind() == JobKind.IMPORT && item.status() == MediaStatus.IMPORTING) {
                importOriginal(item, original, trace);
                jobService.imported(item.mediaId());
            } else {
                trace.begin(JobTrace.Stage.DOWNLOAD);
                storage.download(item.originalKey(), original);
                trace.downloaded(Files.size(original));
                trace.begin(JobTrace.Stage.VERIFY);
                verify(original, item);
            }
            int derivatives = process(item, original, dir, trace);
            log.info("Processed {} (job {}, media {}, {} {}, {} derivatives) in {}: {}", item.originalFilename(), jobId,
                    item.mediaId(), item.type(), megabytes(item.sizeBytes()), derivatives,
                    JobTrace.seconds(trace.totalMillis()), trace.summary());
        } catch (UnsupportedMediaException | ChecksumMismatchException | IllegalArgumentException e) {
            jobService.fail(jobId, e.getMessage(), detailOf(e), false, trace).ifPresent(this::deleteQuietly);
        } catch (Exception e) {
            log.debug("Job {} failed", jobId, e);
            jobService.fail(jobId, e.getClass().getSimpleName() + ": " + e.getMessage(), detailOf(e), true, trace)
                    .ifPresent(this::deleteQuietly);
        } finally {
            deleteRecursively(dir);
        }
    }

    /** What an admin needs to see why it failed: the tool's own output, or else the exception and its causes. */
    static String detailOf(Throwable e) {
        if (e instanceof UnsupportedMediaException u && u.detail() != null) {
            return u.detail();
        }
        if (e instanceof ToolFailedException t && t.detail() != null) {
            return t.detail();
        }
        if (e instanceof ChecksumMismatchException c) {
            return c.detail;
        }
        if (e instanceof UnsupportedMediaException) {
            return null; // the message says it all
        }
        StringWriter text = new StringWriter();
        e.printStackTrace(new PrintWriter(text));
        String trace = text.toString();
        return trace.length() > 6000 ? trace.substring(0, 6000) + "\n…" : trace;
    }

    private static String megabytes(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0);
    }

    /**
     * Puts the scan item's bytes at the media's original key and leaves a verified local copy in {@code target}.
     * Sources are only read, never changed.
     */
    private void importOriginal(JobService.WorkItem item, Path target, JobTrace trace) throws Exception {
        trace.begin(JobTrace.Stage.COPY);
        JobService.ImportSource source = jobService.importSource(item.scanItemId());
        if (source.source() == ScanSource.LOCAL) {
            Path file = ImportPaths.resolve(properties.importRoot(), source.root(), source.path());
            if (!Files.isRegularFile(file)) {
                throw new UnsupportedMediaException("The file is no longer in the import folder");
            }
            try (InputStream in = Files.newInputStream(file); OutputStream out = Files.newOutputStream(target)) {
                requireSame(Hashing.sha256(in, out), item);
            }
            trace.begin(JobTrace.Stage.UPLOAD);
            storage.upload(item.originalKey(), target, item.mimeType());
            trace.uploaded(Files.size(target));
        } else if (source.source() == ScanSource.S3) {
            storage.copyFrom(source.bucket(), source.path(), item.originalKey(), item.mimeType());
            trace.begin(JobTrace.Stage.DOWNLOAD);
            storage.download(item.originalKey(), target);
            trace.downloaded(Files.size(target));
            trace.begin(JobTrace.Stage.VERIFY);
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

    /** @return the number of derivatives made */
    private int process(JobService.WorkItem item, Path original, Path dir, JobTrace trace) throws Exception {
        if (item.type() == MediaType.VIDEO) {
            return processVideo(item, original, dir, trace);
        }
        trace.begin(JobTrace.Stage.METADATA);
        PhotoMetadata metadata = MetadataReader.read(original, properties.defaultZone());
        // RAW files are shown through the JPEG the camera embedded. ImageIO always reads that one, and unlike
        // vipsthumbnail it applies the orientation we pass (the embedded JPEG often doesn't carry it itself).
        boolean raw = MediaFormats.isRaw(item.mimeType());
        if (raw) {
            trace.begin(JobTrace.Stage.RAW_PREVIEW);
        }
        Path picture = raw ? RawPreview.extract(original, dir.resolve("embedded.jpg")) : original;
        trace.begin(JobTrace.Stage.RESIZE);
        String mimeType = raw ? "image/jpeg" : item.mimeType();
        ImageResizer pictureResizer = raw ? RAW_RESIZER : resizer;
        ImageResizer.Dimensions stored = pictureResizer.dimensions(picture, mimeType);
        int width = metadata.swapsDimensions() ? stored.height() : stored.width();
        int height = metadata.swapsDimensions() ? stored.width() : stored.height();

        List<JobService.GeneratedDerivative> derivatives = new ArrayList<>();
        ImageResizer.Resized thumb = pictureResizer.resize(picture, mimeType, dir.resolve("thumb"),
                properties.thumbSize(), metadata.orientation());
        derivatives.add(store(item, DerivativeKind.THUMB, thumb, trace));
        trace.begin(JobTrace.Stage.RESIZE);
        ImageResizer.Resized preview = pictureResizer.resize(picture, mimeType, dir.resolve("preview"),
                properties.previewSize(), metadata.orientation());
        derivatives.add(store(item, DerivativeKind.PREVIEW, preview, trace));
        trace.begin(JobTrace.Stage.RESIZE);
        Long dhash = hash(pictureResizer, thumb, trace);
        trace.begin(JobTrace.Stage.SAVE);
        jobService.finish(item.jobId(), item.mediaId(), MediaFacts.photo(metadata, width, height, dhash), derivatives,
                trace);
        return derivatives.size();
    }

    /** Only used for the near-duplicate report, so a failure here never fails the photo. */
    private static Long hash(ImageResizer resizer, ImageResizer.Resized thumb, JobTrace trace) {
        try {
            return PerceptualHash.of(resizer.open(thumb.file()));
        } catch (Exception e) {
            log.warn("No perceptual hash: {}", e.getMessage());
            trace.note("No perceptual hash (similar photos won't find it): " + e.getMessage());
            return null;
        }
    }

    private int processVideo(JobService.WorkItem item, Path original, Path dir, JobTrace trace) throws Exception {
        trace.begin(JobTrace.Stage.PROBE);
        VideoInfo info = videoTools.probe(original, trace::note);
        // ffmpeg applies the rotation itself, so the poster is already upright (orientation 1).
        trace.begin(JobTrace.Stage.POSTER);
        Path poster = videoTools.poster(original, info, dir);
        List<JobService.GeneratedDerivative> derivatives = new ArrayList<>();
        trace.begin(JobTrace.Stage.RESIZE);
        derivatives.add(store(item, DerivativeKind.THUMB,
                resizer.resize(poster, "image/jpeg", dir.resolve("thumb"), properties.thumbSize(), 1), trace));
        trace.begin(JobTrace.Stage.RESIZE);
        derivatives.add(store(item, DerivativeKind.PREVIEW,
                resizer.resize(poster, "image/jpeg", dir.resolve("preview"), properties.previewSize(), 1), trace));
        if (!info.browserSafe(item.extension())) {
            trace.begin(JobTrace.Stage.TRANSCODE);
            derivatives.add(storePlayback(item, videoTools.playbackCopy(original, info, dir), trace));
        }
        hoverClip(item, original, info, dir, trace).ifPresent(derivatives::add);
        MediaFacts facts = MediaFacts.video(info);
        if (facts.width() == null || facts.height() == null) {
            JobService.GeneratedDerivative preview = derivatives.get(1);
            facts = new MediaFacts(preview.width(), preview.height(), facts.durationMs(), facts.takenAt(),
                    facts.cameraMake(), facts.cameraModel(), null, null, null, null, null, facts.latitude(),
                    facts.longitude(), facts.videoCodec(), facts.audioCodec(), null);
        }
        trace.begin(JobTrace.Stage.SAVE);
        jobService.finish(item.jobId(), item.mediaId(), facts, derivatives, trace);
        return derivatives.size();
    }

    /** For videos already in the library: only the hover preview, added beside their other derivatives. */
    private void makeClipOnly(JobService.WorkItem item, Path original, Path dir, JobTrace trace) throws Exception {
        trace.begin(JobTrace.Stage.PROBE);
        VideoInfo info = videoTools.probe(original, trace::note);
        trace.begin(JobTrace.Stage.CLIP);
        Path clip = videoTools.hoverClip(original, info, dir);
        JobService.GeneratedDerivative derivative = storeClip(item, clip, trace);
        trace.begin(JobTrace.Stage.SAVE);
        jobService.finishExtra(item.jobId(), item.mediaId(), derivative, trace);
    }

    /** For videos put in an album: a copy without the original's metadata (place, camera), added beside the rest. */
    private void makePlaybackOnly(JobService.WorkItem item, Path original, Path dir, JobTrace trace) throws Exception {
        trace.begin(JobTrace.Stage.PROBE);
        VideoInfo info = videoTools.probe(original, trace::note);
        trace.begin(JobTrace.Stage.TRANSCODE);
        Path copy = info.browserSafe(item.extension())
                ? videoTools.cleanCopy(original, dir)
                : videoTools.playbackCopy(original, info, dir);
        JobService.GeneratedDerivative derivative = storePlayback(item, copy, trace);
        trace.begin(JobTrace.Stage.SAVE);
        jobService.finishExtra(item.jobId(), item.mediaId(), derivative, trace);
    }

    private JobService.GeneratedDerivative storePlayback(JobService.WorkItem item, Path playback, JobTrace trace)
            throws Exception {
        VideoInfo copy = videoTools.probe(playback, trace::note);
        String key = "derivatives/" + item.mediaId() + "/playback.mp4";
        trace.begin(JobTrace.Stage.UPLOAD);
        storage.upload(key, playback, "video/mp4");
        trace.uploaded(Files.size(playback));
        return new JobService.GeneratedDerivative(DerivativeKind.PLAYBACK, key, "video/mp4", orZero(copy.width()),
                orZero(copy.height()), Files.size(playback));
    }

    /** A nicety: when it can't be made, the video is still fine, so the attempt only notes why. */
    private Optional<JobService.GeneratedDerivative> hoverClip(JobService.WorkItem item, Path original,
            VideoInfo info, Path dir, JobTrace trace) {
        try {
            trace.begin(JobTrace.Stage.CLIP);
            return Optional.of(storeClip(item, videoTools.hoverClip(original, info, dir), trace));
        } catch (Exception e) {
            log.warn("No hover preview for {} (media {}): {}", item.originalFilename(), item.mediaId(),
                    e.getMessage());
            trace.note("No hover preview: " + e.getMessage());
            return Optional.empty();
        }
    }

    private JobService.GeneratedDerivative storeClip(JobService.WorkItem item, Path clip, JobTrace trace)
            throws IOException {
        String key = "derivatives/" + item.mediaId() + "/clip.mp4";
        trace.begin(JobTrace.Stage.UPLOAD);
        storage.upload(key, clip, "video/mp4");
        trace.uploaded(Files.size(clip));
        return new JobService.GeneratedDerivative(DerivativeKind.CLIP, key, "video/mp4", 0, 0, Files.size(clip));
    }

    private JobService.GeneratedDerivative store(JobService.WorkItem item, DerivativeKind kind,
            ImageResizer.Resized resized, JobTrace trace) throws IOException {
        trace.begin(JobTrace.Stage.UPLOAD);
        String name = kind.name().toLowerCase(Locale.ROOT);
        String extension = resized.mimeType().equals("image/webp") ? "webp" : "jpg";
        String key = "derivatives/" + item.mediaId() + "/" + name + "." + extension;
        storage.upload(key, resized.file(), resized.mimeType());
        trace.uploaded(Files.size(resized.file()));
        return new JobService.GeneratedDerivative(kind, key, resized.mimeType(), resized.width(), resized.height(),
                Files.size(resized.file()));
    }

    /** The bytes in the bucket must be the file that was hashed before uploading (or when scanning). */
    private static void verify(Path file, JobService.WorkItem item) throws Exception {
        if (Files.size(file) != item.sizeBytes()) {
            throw new ChecksumMismatchException("The stored file is incomplete",
                    "expected " + item.sizeBytes() + " bytes, found " + Files.size(file));
        }
        requireSame(Hashing.sha256(file), item);
    }

    private static void requireSame(String sha256, JobService.WorkItem item) throws ChecksumMismatchException {
        if (!sha256.equals(item.sha256())) {
            throw new ChecksumMismatchException(item.kind() == JobKind.IMPORT
                    ? "The file changed since it was scanned; scan again"
                    : "The uploaded file doesn't match its checksum",
                    "expected SHA-256 " + item.sha256() + "\nfound    SHA-256 " + sha256);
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
        private final String detail;

        ChecksumMismatchException(String message, String detail) {
            super(message);
            this.detail = detail;
        }
    }
}
