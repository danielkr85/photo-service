package com.narvalo.photoservice.scanning;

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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Runs LOCAL and S3 scans in the background, one virtual thread per scan: counts the files, then hashes and
 * classifies each one. Sources are only read. A file whose path, size and modification time match an earlier scan
 * of the same place reuses that scan's hash instead of being read again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScanWalker {

    /** How often (in files) progress is saved and cancellation checked. */
    private static final int PROGRESS_EVERY = 25;

    private final ScanRecorder recorder;
    private final ScanRepository scanRepository;
    private final ObjectStorage storage;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final Map<Long, Thread> running = new ConcurrentHashMap<>();

    /** What to walk: a folder (already checked to be below the import root) or a bucket prefix. */
    public record Target(long scanId, ScanSource source, Path folder, String bucket, String prefix) { }

    public void start(Target target) {
        Thread thread = Thread.ofVirtual().name("scan-" + target.scanId()).unstarted(() -> run(target));
        running.put(target.scanId(), thread);
        thread.start();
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
        }
    }

    private void walkLocal(Target target, Progress progress) throws IOException {
        Path root = target.folder();
        int[] count = {0};
        visit(root, file -> count[0]++);
        recorder.found(target.scanId(), count[0]);
        String location = root.toString();
        visit(root, file -> {
            String path = root.relativize(file).toString().replace('\\', '/');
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
                        sha256 = Hashing.sha256(file);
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

    private void walkS3(Target target, Progress progress) {
        int[] count = {0};
        storage.list(target.bucket(), target.prefix(), o -> {
            if (!o.key().endsWith("/")) {
                count[0]++;
            }
        });
        recorder.found(target.scanId(), count[0]);
        storage.list(target.bucket(), target.prefix(), o -> {
            if (o.key().endsWith("/")) {
                return; // folder marker
            }
            String sha256 = null;
            String error = null;
            if (ScanRecorder.supported(o.key())) {
                sha256 = recorder.knownHash(target.scanId(), ScanSource.S3, target.bucket(), o.key(), o.size(),
                        o.lastModified()).orElse(null);
                if (sha256 == null) {
                    try (InputStream in = storage.open(target.bucket(), o.key())) {
                        sha256 = Hashing.sha256(in, null);
                    } catch (IOException | RuntimeException e) {
                        error = "Could not read the object: " + message(e);
                    }
                }
            }
            recorder.record(target.scanId(),
                    new ScanRecorder.Candidate(o.key(), o.size(), o.lastModified(), error == null ? sha256 : null,
                            error));
            progress.step();
        });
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

        Progress(long scanId) {
            this.scanId = scanId;
        }

        void step() {
            processed++;
            if (processed % PROGRESS_EVERY == 0 && !recorder.progress(scanId, processed)) {
                throw new Cancelled();
            }
        }
    }

    private static final class Cancelled extends RuntimeException {
        Cancelled() {
            super(null, null, false, false);
        }
    }
}
