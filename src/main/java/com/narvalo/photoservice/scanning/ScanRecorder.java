package com.narvalo.photoservice.scanning;

import com.narvalo.photoservice.entity.ScanDateSource;
import com.narvalo.photoservice.service.MediaKeys;

import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.Scan;
import com.narvalo.photoservice.entity.ScanClassification;
import com.narvalo.photoservice.entity.ScanItem;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.entity.ScanStatus;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.ScanItemRepository;
import com.narvalo.photoservice.repository.ScanRepository;
import com.narvalo.photoservice.repository.ScanSidecarRepository;
import com.narvalo.photoservice.service.MediaFormats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Database side of scanning: classifies found files against the library and records progress. Short transactions,
 * so a scan of a million files never holds one open.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScanRecorder {

    private final ScanRepository scanRepository;
    private final ScanItemRepository itemRepository;
    private final MediaRepository mediaRepository;
    private final ScanSidecarRepository sidecarRepository;
    private final Clock clock;

    /**
     * A file as found: {@code sha256} null for unsupported or unreadable files, {@code error} for the latter.
     * {@code takenAt} is its date for when the file has none of its own.
     */
    public record Candidate(String path, long size, Instant lastModified, String sha256, String error,
            Instant takenAt, ScanDateSource takenAtSource) {

        /** A file dated by its last-modified time (LOCAL and BROWSER scans). */
        public Candidate(String path, long size, Instant lastModified, String sha256, String error) {
            this(path, size, lastModified, sha256, error, lastModified, ScanDateSource.FILE_MTIME);
        }
    }

    /** Whether a path names a photo or video the library accepts (so it is worth hashing). */
    public static boolean supported(String path) {
        return MediaFormats.detect(null, path).isPresent();
    }

    /** A Takeout JSON file as found. */
    public record FoundSidecar(String path, TakeoutSidecar sidecar) { }

    /** Keeps Takeout JSON files for the photos recorded after them; false once the scan was cancelled. */
    @Transactional
    public boolean addSidecars(long scanId, List<FoundSidecar> found) {
        if (!progress(scanId, 0)) {
            return false;
        }
        sidecarRepository.add(scanId, found.stream().map(f -> new ScanSidecarRepository.Named(
                TakeoutNames.folder(f.path()), TakeoutNames.jsonName(f.path()), f.sidecar())).toList());
        return true;
    }

    private Optional<TakeoutSidecar> sidecarOf(long scanId, String path) {
        if (!sidecarRepository.any(scanId)) {
            return Optional.empty();
        }
        String folder = TakeoutNames.folder(path);
        return TakeoutNames.candidates(MediaKeys.fileName(path)).stream()
                .map(names -> sidecarRepository.find(scanId, folder, names))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /**
     * Classifies one file: ERROR if unreadable, UNSUPPORTED if not a photo/video, IN_LIBRARY if the library has the
     * same content, DUPLICATE_IN_SCAN if an earlier file of this scan has it, TRASHED if it was in Google's trash
     * (Takeout), else NEW. With a Takeout JSON file, that also dates and describes it.
     */
    @Transactional
    public ScanItem record(long scanId, Candidate c) {
        TakeoutSidecar sidecar = supported(c.path()) ? sidecarOf(scanId, c.path()).orElse(null) : null;
        Instant googleDate = sidecar != null ? MediaKeys.plausibleFileDate(sidecar.takenAt(), now()) : null;
        Instant takenAt = googleDate != null ? googleDate : MediaKeys.plausibleFileDate(c.takenAt(), now());
        ScanDateSource source = googleDate != null ? ScanDateSource.TAKEOUT : c.takenAtSource();
        if (source == ScanDateSource.FILE_MTIME) {
            Instant year = TakeoutNames.year(c.path(), takenAt)
                    .map(date -> MediaKeys.plausibleFileDate(date, now())).orElse(null);
            if (year != null) {
                takenAt = year;
                source = ScanDateSource.FOLDER;
            }
        }
        ScanItem.ScanItemBuilder item = ScanItem.builder()
                .scanId(scanId)
                .path(c.path())
                .sizeBytes(c.size())
                .lastModified(c.lastModified() != null ? c.lastModified().truncatedTo(ChronoUnit.MICROS) : null)
                .takenAt(takenAt)
                .takenAtSource(takenAt != null ? source : null)
                .sha256(c.sha256())
                .createdAt(now());
        if (c.error() != null) {
            item.classification(ScanClassification.ERROR).error(abbreviate(c.error()));
        } else if (!supported(c.path())) {
            item.classification(ScanClassification.UNSUPPORTED);
        } else if (c.sha256() == null) {
            item.classification(ScanClassification.ERROR).error("No checksum was sent for this file");
        } else {
            Optional<Media> inLibrary = mediaRepository.findBySha256(c.sha256())
                    .filter(m -> m.getStatus() != MediaStatus.UPLOADING);
            Optional<ScanItem> first = inLibrary.isPresent() ? Optional.empty()
                    : itemRepository.findFirstByScanIdAndSha256AndClassificationOrderByIdAsc(scanId, c.sha256(),
                            ScanClassification.NEW);
            if (inLibrary.isPresent()) {
                item.classification(ScanClassification.IN_LIBRARY).matchedMediaId(inLibrary.get().getId());
            } else if (first.isPresent()) {
                item.classification(ScanClassification.DUPLICATE_IN_SCAN).matchedItemId(first.get().getId());
            } else if (sidecar != null && sidecar.trashed()) {
                item.classification(ScanClassification.TRASHED);
            } else {
                item.classification(ScanClassification.NEW);
            }
        }
        ScanItem saved = item.build();
        if (sidecar != null) {
            saved.setLatitude(sidecar.latitude());
            saved.setLongitude(sidecar.longitude());
            saved.setDescription(sidecar.description());
            saved.setSensitive(sidecar.locked());
        }
        return itemRepository.save(saved);
    }

    /** The hash an earlier scan of the same place recorded for an unchanged file, if any. */
    public Optional<String> knownHash(long scanId, ScanSource source, String location, String path, long size,
            Instant lastModified) {
        if (lastModified == null) {
            return Optional.empty();
        }
        return itemRepository.findKnownHash(scanId, source, location, path, size,
                lastModified.truncatedTo(ChronoUnit.MICROS));
    }

    @Transactional
    public void found(long scanId, int files) {
        scanRepository.findById(scanId).ifPresent(scan -> scan.setFilesFound(files));
    }

    /** Records progress; false once the scan was cancelled (or deleted), so the walker stops. */
    @Transactional
    public boolean progress(long scanId, int processed) {
        Scan scan = scanRepository.findById(scanId).orElse(null);
        if (scan == null || scan.getStatus() != ScanStatus.RUNNING) {
            return false;
        }
        scan.setFilesProcessed(processed);
        return true;
    }

    @Transactional
    public void complete(long scanId, int processed) {
        sidecarRepository.deleteAll(scanId);
        scanRepository.findById(scanId).filter(s -> s.getStatus() == ScanStatus.RUNNING).ifPresent(scan -> {
            scan.setFilesProcessed(processed);
            scan.setFilesFound(Math.max(scan.getFilesFound(), processed));
            scan.setStatus(ScanStatus.COMPLETED);
            scan.setFinishedAt(now());
            log.info("Scan {} completed: {} files", scanId, processed);
        });
    }

    @Transactional
    public void fail(long scanId, int processed, String error) {
        sidecarRepository.deleteAll(scanId);
        scanRepository.findById(scanId).filter(s -> s.getStatus() == ScanStatus.RUNNING).ifPresent(scan -> {
            scan.setFilesProcessed(processed);
            scan.setStatus(ScanStatus.FAILED);
            scan.setError(abbreviate(error));
            scan.setFinishedAt(now());
            log.warn("Scan {} failed: {}", scanId, error);
        });
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String abbreviate(String text) {
        String value = text == null || text.isBlank() ? "Unknown error" : text.strip();
        return value.length() > 1000 ? value.substring(0, 999) + "…" : value;
    }
}
