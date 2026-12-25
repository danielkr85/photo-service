package com.narvalo.photoservice.scanning;

import com.narvalo.photoservice.entity.ScanDateSource;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.service.MediaKeys;
import java.util.Optional;

import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.processing.Hashing;
import com.narvalo.photoservice.repository.ScanRepository;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Runs LOCAL and S3 scans in the background, one virtual thread per scan: counts the files, then hashes and
 * classifies each one. Sources are only read. A file whose path, size and modification time match an earlier scan
 * of the same place reuses that scan's hash instead of being read again. S3 files are dated, for when they have no
 * date of their own, by a saved modification time tag, else a {@code year=/month=/day=} folder, else the time
 * they were stored. In LOCAL folders, the JSON files of a Google Takeout are read first (see {@link TakeoutNames}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScanWalker {

    /** Progress is saved and cancellation checked every this many files, or every {@link #SAVE_EVERY}. */
    private static final int PROGRESS_EVERY = 25;
    /** Takeout JSON files are saved this many at a time. */
    private static final int SIDECAR_BATCH = 500;
    private static final long SAVE_EVERY = java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
    /** While a file is being read, a log line this often; a read that took longer is logged when it ends. */
    private static final long LOG_EVERY = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);

    private final ScanRecorder recorder;
    private final ScanRepository scanRepository;
    private final ObjectStorage storage;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final ProcessingProperties properties;
    private final Map<Long, Thread> running = new ConcurrentHashMap<>();
    private final Map<Long, Tracked> reading = new ConcurrentHashMap<>();

    /** What to walk: a folder (already checked to be below the import root) or a bucket prefix. */
    public record Target(long scanId, ScanSource source, Path folder, String bucket, String prefix) { }

    public void start(Target target) {
        Thread thread = Thread.ofVirtual().name("scan-" + target.scanId()).unstarted(() -> run(target));
        running.put(target.scanId(), thread);
        thread.start();
    }

    /** The file a running scan is reading (to hash it) right now, and how far it has got. */
    public record Reading(String path, long bytesRead, long size, Instant startedAt) { }

    /** What a scan is reading right now; empty between files and when it isn't running. */
    public Optional<Reading> reading(long scanId) {
        Tracked tracked = reading.get(scanId);
        return tracked == null ? Optional.empty()
                : Optional.of(new Reading(tracked.path, tracked.read, tracked.size, tracked.startedAt));
    }

    /** Waits for a scan's walk to end (tests). */
    public void await(long scanId) throws InterruptedException {
        Thread thread = running.get(scanId);
        if (thread != null) {
            thread.join();
        }
    }

    /** A walk can't resume after a restart: mark the ones that were running as failed. */
    @EventListener(ApplicationReadyEvent.class)
    public void failInterrupted() {
        Integer failed = transactions.execute(status -> scanRepository.failRunning(
                EnumSet.of(ScanSource.LOCAL, ScanSource.S3),
                "The server restarted during the scan; start it again", clock.instant()));
        if (failed != null && failed > 0) {
            log.warn("Marked {} interrupted scans as failed", failed);
        }
    }

    private void run(Target target) {
        Progress progress = new Progress(target.scanId());
        try {
            if (target.source() == ScanSource.LOCAL) {
                walkLocal(target, progress);
            } else {
                walkS3(target, progress);
            }
            recorder.complete(target.scanId(), progress.processed);
        } catch (Cancelled e) {
            log.info("Scan {} cancelled after {} files", target.scanId(), progress.processed);
        } catch (Exception e) {
            log.debug("Scan {} failed", target.scanId(), e);
            recorder.fail(target.scanId(), progress.processed, message(e));
        } finally {
            running.remove(target.scanId());
            reading.remove(target.scanId());
        }
    }

    private void walkLocal(Target target, Progress progress) throws IOException {
        Path root = target.folder();
        int[] count = {0};
        Set<String> sidecars = new HashSet<>();
        List<ScanRecorder.FoundSidecar> batch = new ArrayList<>();
        visit(root, file -> {
            Optional<TakeoutSidecar> sidecar = sidecar(file);
            if (sidecar.isEmpty()) {
                count[0]++;
                return;
            }
            String path = relative(root, file);
            sidecars.add(path);
            batch.add(new ScanRecorder.FoundSidecar(path, sidecar.get()));
            if (batch.size() == SIDECAR_BATCH) {
                save(target.scanId(), batch);
            }
        });
        save(target.scanId(), batch);
        if (!sidecars.isEmpty()) {
            log.info("Scan {}: {} Google Takeout files describe the photos", target.scanId(), sidecars.size());
        }
        recorder.found(target.scanId(), count[0]);
        String location = root.toString();
        visit(root, file -> {
            String path = relative(root, file);
            if (sidecars.contains(path)) {
                return;
            }
            long size = 0;
            Instant modified = null;
            String sha256 = null;
            String error = null;
            try {
                BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
                size = attributes.size();
                modified = attributes.lastModifiedTime().toInstant();
                if (ScanRecorder.supported(path)) {
                    sha256 = recorder.knownHash(target.scanId(), ScanSource.LOCAL, location, path, size, modified)
                            .orElse(null);
                    if (sha256 == null) {
                        try (InputStream in = progress.track(path, size, Files.newInputStream(file))) {
                            sha256 = Hashing.sha256(in, null);
                        }
                    }
                }
            } catch (IOException e) {
                sha256 = null;
                error = "Could not read the file: " + message(e);
            }
            recorder.record(target.scanId(), new ScanRecorder.Candidate(path, size, modified, sha256, error));
            progress.step();
        });
    }

    private void save(long scanId, List<ScanRecorder.FoundSidecar> batch) {
        if (!batch.isEmpty() && !recorder.addSidecars(scanId, List.copyOf(batch))) {
            throw new Cancelled();
        }
        batch.clear();
    }

    private static Optional<TakeoutSidecar> sidecar(Path file) {
        if (!TakeoutSidecar.named(file.toString())) {
            return Optional.empty();
        }
        try {
            return Files.size(file) > TakeoutSidecar.MAX_LENGTH ? Optional.empty()
                    : TakeoutSidecar.parse(Files.readString(file));
        } catch (IOException e) {
            return Optional.empty(); // listed like any other file, which says what is wrong with it
        }
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private void walkS3(Target target, Progress progress) {
        int[] count = {0};
        storage.list(target.bucket(), target.prefix(), o -> {
            if (!o.key().endsWith("/")) {
                count[0]++;
            }
        });
        recorder.found(target.scanId(), count[0]);
        boolean[] tagsAllowed = {true};
        storage.list(target.bucket(), target.prefix(), o -> {
            if (o.key().endsWith("/")) {
                return; // folder marker
            }
            String sha256 = null;
            String error = null;
            Instant takenAt = o.lastModified();
            ScanDateSource dateSource = ScanDateSource.STORED;
            if (ScanRecorder.supported(o.key())) {
                Optional<Instant> tagged = tagsAllowed[0]
                        ? plausible(tags(target.bucket(), o.key(), tagsAllowed)
                                .flatMap(tags -> CaptureDates.fromTags(tags, properties.defaultZone())))
                        : Optional.empty();
                Optional<Instant> folder = plausible(CaptureDates.fromFolder(o.key(), properties.defaultZone()));
                if (tagged.isPresent()) {
                    takenAt = tagged.get();
                    dateSource = ScanDateSource.MTIME_TAG;
                } else if (folder.isPresent()) {
                    takenAt = folder.get();
                    dateSource = ScanDateSource.FOLDER;
                }
                sha256 = recorder.knownHash(target.scanId(), ScanSource.S3, target.bucket(), o.key(), o.size(),
                        o.lastModified()).orElse(null);
                if (sha256 == null) {
                    try (InputStream in = progress.track(o.key(), o.size(),
                            storage.open(target.bucket(), o.key(), o.size()))) {
                        sha256 = Hashing.sha256(in, null);
                    } catch (Cancelled e) {
                        throw e;
                    } catch (IOException | RuntimeException e) {
                        error = "Could not read the object: " + message(e);
                    }
                }
            }
            recorder.record(target.scanId(),
                    new ScanRecorder.Candidate(o.key(), o.size(), o.lastModified(), error == null ? sha256 : null,
                            error, takenAt, dateSource));
            progress.step();
        });
    }

    /**
     * An object's tags, or empty if they can't be read. Without permission to read tags (an older IAM policy), the
     * rest of the scan stops asking and dates files by folder or storage time.
     */
    private Optional<Map<String, String>> tags(String bucket, String key, boolean[] allowed) {
        try {
            return Optional.of(storage.tags(bucket, key));
        } catch (ObjectStorage.NotAllowedException e) {
            allowed[0] = false;
            log.warn("{}; files are dated by folder or by when they were stored", e.getMessage());
        } catch (RuntimeException e) {
            log.debug("Could not read the tags of {} in {}", key, bucket, e);
        }
        return Optional.empty();
    }

    private Optional<Instant> plausible(Optional<Instant> date) {
        return date.map(d -> MediaKeys.plausibleFileDate(d, clock.instant()));
    }

    /** Regular files below {@code root}, skipping hidden files and folders and NAS thumbnail folders. */
    private static void visit(Path root, Consumer<Path> consumer) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String name = dir.getFileName() != null ? dir.getFileName().toString() : "";
                return !dir.equals(root) && (name.startsWith(".") || name.equals("@eaDir")
                        || name.equals("$RECYCLE.BIN") || name.equals("System Volume Information"))
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && !file.getFileName().toString().startsWith(".")) {
                    consumer.accept(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE; // unreadable folder: skip it
            }
        });
    }

    private static String message(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    private final class Progress {
        private final long scanId;
        private int processed;
        private long lastSave = System.nanoTime();

        Progress(long scanId) {
            this.scanId = scanId;
        }

        void step() {
            processed++;
            if (processed % PROGRESS_EVERY == 0 || System.nanoTime() - lastSave >= SAVE_EVERY) {
                save();
            }
        }

        /** Saves the count and stops the walk if the scan was cancelled. */
        void save() {
            lastSave = System.nanoTime();
            if (!recorder.progress(scanId, processed)) {
                throw new Cancelled();
            }
        }

        /** {@code in}, counted as {@code path} is read: shown on the scan, logged, and checked for cancelling. */
        InputStream track(String path, long size, InputStream in) {
            return new Tracked(this, path, size, in);
        }
    }

    /** A file being hashed. Read and closed on the walk's thread; the scan page reads its fields. */
    private final class Tracked extends FilterInputStream {
        private final Progress progress;
        private final String path;
        private final long size;
        private final Instant startedAt = clock.instant();
        private final long started = System.nanoTime();
        private long lastLog = started;
        private volatile long read;

        Tracked(Progress progress, String path, long size, InputStream in) {
            super(in);
            this.progress = progress;
            this.path = path;
            this.size = size;
            reading.put(progress.scanId, this);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                counted(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n > 0) {
                counted(n);
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            reading.remove(progress.scanId, this);
            long now = System.nanoTime();
            if (now - started >= LOG_EVERY) {
                log.info("Scan {}: read {} ({}) in {} s, {}", progress.scanId, path, megabytes(read),
                        (now - started) / 1_000_000_000, rate(read, now - started));
            }
            super.close();
        }

        private void counted(int n) {
            read += n;
            long now = System.nanoTime();
            if (now - lastLog >= LOG_EVERY) {
                lastLog = now;
                log.info("Scan {}: reading {}, {} of {} ({})", progress.scanId, path, megabytes(read),
                        megabytes(size), rate(read, now - started));
            }
            if (now - progress.lastSave >= SAVE_EVERY) {
                progress.save();
            }
        }
    }

    private static String megabytes(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1e6);
    }

    private static String rate(long bytes, long nanos) {
        return String.format(java.util.Locale.ROOT, "%.1f MB/s", nanos == 0 ? 0 : bytes * 1e3 / nanos);
    }

    private static final class Cancelled extends RuntimeException {
        Cancelled() {
            super(null, null, false, false);
        }
    }
}
