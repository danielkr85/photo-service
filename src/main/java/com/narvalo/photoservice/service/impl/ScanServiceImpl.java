package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.ScanImportRequestDto;
import com.narvalo.photoservice.dto.request.ScanItemsRequestDto;
import com.narvalo.photoservice.dto.request.ScanRequestDto;
import com.narvalo.photoservice.dto.request.ScanSidecarsRequestDto;
import com.narvalo.photoservice.dto.request.UploadRequestDto;
import com.narvalo.photoservice.dto.response.ImportFolderDto;
import com.narvalo.photoservice.dto.response.ScanImportResponseDto;
import com.narvalo.photoservice.dto.response.ScanItemDto;
import com.narvalo.photoservice.dto.response.ScanItemPageDto;
import com.narvalo.photoservice.dto.response.ScanResponseDto;
import com.narvalo.photoservice.dto.response.ScanSidecarsResponseDto;
import com.narvalo.photoservice.dto.response.UploadResponseDto;
import com.narvalo.photoservice.entity.ImportStatus;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.Scan;
import com.narvalo.photoservice.entity.ScanClassification;
import com.narvalo.photoservice.entity.ScanDateSource;
import com.narvalo.photoservice.entity.ScanItem;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.entity.ScanStatus;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.mapper.ScanMapper;
import com.narvalo.photoservice.processing.ImportPaths;
import com.narvalo.photoservice.processing.JobService;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.ScanItemRepository;
import com.narvalo.photoservice.repository.ScanRepository;
import com.narvalo.photoservice.repository.ScanSidecarRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.scanning.ScanRecorder;
import com.narvalo.photoservice.scanning.ScanWalker;
import com.narvalo.photoservice.scanning.TakeoutSidecar;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.MediaFormats;
import com.narvalo.photoservice.service.MediaKeys;
import com.narvalo.photoservice.service.ScanService;
import com.narvalo.photoservice.service.UploadService;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScanServiceImpl implements ScanService {

    private static final Sort PATH_ORDER = Sort.by("path", "id");
    private static final int CSV_PAGE = 1000;

    private final ScanRepository scanRepository;
    private final ScanItemRepository itemRepository;
    private final ScanSidecarRepository sidecarRepository;
    private final MediaRepository mediaRepository;
    private final UserRepository userRepository;
    private final ScanRecorder recorder;
    private final ScanWalker walker;
    private final JobService jobService;
    private final UploadService uploadService;
    private final ObjectStorage storage;
    private final ProcessingProperties properties;
    private final CurrentUser currentUser;
    private final Clock clock;

    @Override
    public List<ScanResponseDto> listScans() {
        return scanRepository.findAllByOrderByStartedAtDesc().stream().map(this::toDto).toList();
    }

    @Override
    public ScanResponseDto getScan(Long id) {
        return toDto(scanRepository.findWithOwnerById(id).orElseThrow(() -> notFound(id)));
    }

    @Override
    @Transactional
    public ScanResponseDto startScan(ScanRequestDto request) {
        User owner = userRepository.findById(request.targetOwnerId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + request.targetOwnerId()));
        Scan.ScanBuilder scan = Scan.builder()
                .source(request.source())
                .status(ScanStatus.RUNNING)
                .targetOwner(owner)
                .createdBy(currentUser.id())
                .startedAt(now());
        Path folder = null;
        switch (request.source()) {
            case LOCAL -> {
                folder = localFolder(request.root());
                scan.root(folder.toString());
            }
            case BROWSER -> {
                String name = blankToNull(request.root());
                scan.root(name != null ? name : "Folder on this computer");
            }
            case S3 -> {
                String bucket = blankToNull(request.bucket());
                if (bucket == null) {
                    throw new IllegalArgumentException("Bucket is required for an S3 scan");
                }
                String prefix = request.prefix() == null ? "" : request.prefix().strip();
                if (prefix.startsWith("/")) {
                    throw new IllegalArgumentException("The prefix must not start with '/'");
                }
                if (bucket.equals(storage.bucket()) && (prefix.isEmpty() || prefix.startsWith("originals/")
                        || prefix.startsWith("derivatives/"))) {
                    throw new IllegalArgumentException(
                            "That is where the library keeps its own files; scan another prefix or bucket");
                }
                scan.s3Bucket(bucket).s3Prefix(prefix).root("s3://" + bucket + "/" + prefix);
            }
        }
        Scan saved = scanRepository.save(scan.build());
        if (request.source() != ScanSource.BROWSER) {
            ScanWalker.Target target = new ScanWalker.Target(saved.getId(), saved.getSource(), folder,
                    saved.getS3Bucket(), saved.getS3Prefix());
            // The walker reads the scan in its own transactions: start it once this one has committed.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    walker.start(target);
                }
            });
        }
        log.info("Scan {} ({}) started by admin {} for user {}", saved.getId(), saved.getSource(), currentUser.id(),
                owner.getId());
        return toDto(saved);
    }

    @Override
    @Transactional
    public ScanSidecarsResponseDto addSidecars(Long id, ScanSidecarsRequestDto request) {
        Scan scan = scanRepository.lockById(id).orElseThrow(() -> notFound(id));
        requireRunningBrowserScan(scan);
        if (scan.getFilesFound() > 0) {
            throw new IllegalStateException("Send the JSON files before the photos");
        }
        List<ScanRecorder.FoundSidecar> found = request.files().stream()
                .filter(f -> TakeoutSidecar.named(f.path()))
                .flatMap(f -> TakeoutSidecar.parse(f.content())
                        .map(s -> new ScanRecorder.FoundSidecar(f.path(), s)).stream())
                .toList();
        if (!found.isEmpty()) {
            recorder.addSidecars(id, found);
        }
        return new ScanSidecarsResponseDto(found.stream().map(ScanRecorder.FoundSidecar::path).toList());
    }

    @Override
    @Transactional
    public ScanResponseDto addItems(Long id, ScanItemsRequestDto request) {
        Scan scan = scanRepository.lockById(id).orElseThrow(() -> notFound(id));
        requireRunningBrowserScan(scan);
        for (ScanItemsRequestDto.Item item : request.items()) {
            String path = item.path().strip().replace('\\', '/');
            String sha256 = item.error() == null && ScanRecorder.supported(path) ? item.sha256() : null;
            recorder.record(id, new ScanRecorder.Candidate(path, item.size(), item.lastModified(), sha256,
                    blankToNull(item.error())));
        }
        scan.setFilesFound(scan.getFilesFound() + request.items().size());
        scan.setFilesProcessed(scan.getFilesProcessed() + request.items().size());
        return toDto(scan);
    }

    @Override
    @Transactional
    public ScanResponseDto finishScan(Long id) {
        Scan scan = scanRepository.lockById(id).orElseThrow(() -> notFound(id));
        requireRunningBrowserScan(scan);
        sidecarRepository.deleteAll(id);
        scan.setStatus(ScanStatus.COMPLETED);
        scan.setFinishedAt(now());
        return toDto(scan);
    }

    @Override
    @Transactional
    public ScanResponseDto cancelScan(Long id) {
        Scan scan = scanRepository.findWithOwnerById(id).orElseThrow(() -> notFound(id));
        if (scan.getStatus() != ScanStatus.RUNNING) {
            throw new IllegalStateException("This scan is not running");
        }
        sidecarRepository.deleteAll(id);
        scan.setStatus(ScanStatus.CANCELLED);
        scan.setFinishedAt(now());
        log.info("Scan {} cancelled by admin {}", id, currentUser.id());
        return toDto(scan);
    }

    @Override
    @Transactional
    public void deleteScan(Long id) {
        Scan scan = scanRepository.findById(id).orElseThrow(() -> notFound(id));
        if (scan.getStatus() == ScanStatus.RUNNING) {
            throw new IllegalStateException("Cancel the scan before deleting it");
        }
        if (itemRepository.existsByScanIdAndImportStatus(id, ImportStatus.QUEUED)) {
            throw new IllegalStateException("Wait until this scan's imports have finished");
        }
        scanRepository.delete(scan);
        log.info("Scan {} deleted by admin {}", id, currentUser.id());
    }

    @Override
    public ScanItemPageDto getItems(Long id, ScanClassification classification, int page, int size) {
        requireScan(id);
        if (page < 0 || size < 1 || size > 500) {
            throw new IllegalArgumentException("Page must be 0 or more and size between 1 and 500");
        }
        Page<ScanItem> items = load(id, classification, PageRequest.of(page, size, PATH_ORDER));
        return new ScanItemPageDto(toDtos(id, items.getContent()), page, size, items.getTotalElements(),
                items.getTotalPages());
    }

    @Override
    public void writeCsv(Long id, ScanClassification classification, Writer writer) throws IOException {
        requireScan(id);
        writer.write("path,size_bytes,last_modified,sha256,classification,matched_media_id,matched_path,"
                + "import_status,imported_media_id,error,matched_in_trash,taken_at,taken_at_source,"
                + "latitude,longitude,description\r\n");
        for (int page = 0; ; page++) {
            Page<ScanItem> items = load(id, classification, PageRequest.of(page, CSV_PAGE, PATH_ORDER));
            for (ScanItemDto i : toDtos(id, items.getContent())) {
                writer.write(String.join(",", csv(i.path()), String.valueOf(i.sizeBytes()),
                        csv(i.lastModified() != null ? i.lastModified().toString() : null), csv(i.sha256()),
                        i.classification().name(), csv(i.matchedMediaId() != null ? i.matchedMediaId().toString() : null),
                        csv(i.matchedPath()), i.importStatus().name(),
                        csv(i.importedMediaId() != null ? i.importedMediaId().toString() : null), csv(i.error()),
                        String.valueOf(i.matchedInTrash()),
                        csv(i.takenAt() != null ? i.takenAt().toString() : null),
                        i.takenAtSource() != null ? i.takenAtSource().name() : "",
                        i.latitude() != null ? i.latitude().toString() : "",
                        i.longitude() != null ? i.longitude().toString() : "", csv(i.description())));
                writer.write("\r\n");
            }
            if (!items.hasNext()) {
                break;
            }
        }
        writer.flush();
    }

    @Override
    @Transactional
    public ScanImportResponseDto importItems(Long id, ScanImportRequestDto request) {
        Scan scan = scanRepository.findWithOwnerById(id).orElseThrow(() -> notFound(id));
        if (scan.getSource() == ScanSource.BROWSER) {
            throw new IllegalArgumentException("Files from a browser scan are imported by uploading them");
        }
        if (scan.getStatus() == ScanStatus.RUNNING) {
            throw new IllegalStateException("Wait until the scan has finished");
        }
        List<ScanItem> items;
        if (request.importAll()) {
            items = itemRepository.findByScanIdAndClassificationAndImportStatusIn(id, ScanClassification.NEW,
                    List.of(ImportStatus.NONE, ImportStatus.FAILED));
        } else if (request.itemIds() != null && !request.itemIds().isEmpty()) {
            items = itemRepository.findByScanIdAndIdIn(id, new HashSet<>(request.itemIds()));
            if (items.size() != new HashSet<>(request.itemIds()).size()) {
                throw new ResourceNotFoundException("Some items are not part of this scan");
            }
        } else {
            throw new IllegalArgumentException("Choose items to import, or all");
        }

        int queued = 0;
        Instant now = now();
        for (ScanItem item : items) {
            if (item.getClassification() != ScanClassification.NEW
                    || item.getImportStatus() == ImportStatus.QUEUED
                    || item.getImportStatus() == ImportStatus.IMPORTED) {
                continue;
            }
            Media existing = mediaRepository.findBySha256(item.getSha256()).orElse(null);
            if (existing != null) {
                // Uploaded or imported by another scan since this one ran.
                item.setClassification(ScanClassification.IN_LIBRARY);
                item.setMatchedMediaId(existing.getId());
                continue;
            }
            MediaFormats.Format format = MediaFormats.detect(null, item.getPath()).orElse(null);
            if (format == null) {
                continue;
            }
            UUID mediaId = UUID.randomUUID();
            Instant fileDate = MediaKeys.plausibleFileDate(item.getTakenAt(), now);
            Media media = Media.builder()
                    .id(mediaId)
                    .owner(scan.getTargetOwner())
                    .type(format.type())
                    .status(MediaStatus.IMPORTING)
                    .sha256(item.getSha256())
                    .sizeBytes(item.getSizeBytes())
                    .mimeType(format.mimeType())
                    .originalFilename(MediaKeys.fileName(item.getPath()))
                    .originalKey(MediaKeys.originalKey(mediaId, format.extension(), now))
                    .takenAt(fileDate != null ? fileDate : now)
                    .takenAtSource(fileDate != null ? item.getTakenAtSource().takenAtSource() : TakenAtSource.UPLOAD)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            describe(media, item);
            mediaRepository.save(media);
            mediaRepository.flush(); // the job row references it
            jobService.enqueueImport(mediaId, item.getId());
            item.setImportStatus(ImportStatus.QUEUED);
            item.setImportedMediaId(mediaId);
            item.setError(null);
            queued++;
        }
        log.info("Scan {}: {} items queued for import by admin {}", id, queued, currentUser.id());
        return new ScanImportResponseDto(queued, items.size() - queued);
    }

    @Override
    @Transactional
    public UploadResponseDto uploadItem(Long id, Long itemId) {
        Scan scan = scanRepository.findWithOwnerById(id).orElseThrow(() -> notFound(id));
        if (scan.getSource() != ScanSource.BROWSER) {
            throw new IllegalArgumentException("Only files from a browser scan are uploaded");
        }
        ScanItem item = itemRepository.findById(itemId).filter(i -> i.getScanId().equals(id))
                .orElseThrow(() -> new ResourceNotFoundException("Scan item not found with ID: " + itemId));
        if (item.getClassification() != ScanClassification.NEW) {
            throw new IllegalArgumentException("Only new files are imported");
        }
        if (item.getImportStatus() == ImportStatus.IMPORTED) {
            throw new IllegalStateException("This file has already been imported");
        }
        if (item.getImportStatus() == ImportStatus.QUEUED && item.getImportedMediaId() != null
                && mediaRepository.findById(item.getImportedMediaId())
                        .map(m -> m.getStatus() != MediaStatus.UPLOADING).orElse(false)) {
            throw new IllegalStateException("This file is already being imported");
        }
        UploadResponseDto upload = uploadService.startUploadFor(new UploadRequestDto(
                MediaKeys.fileName(item.getPath()), item.getSizeBytes(), null, item.getSha256(),
                item.getLastModified()), scan.getTargetOwner().getId());
        mediaRepository.findById(upload.mediaId()).ifPresent(media -> describe(media, item));
        item.setImportStatus(ImportStatus.QUEUED);
        item.setImportedMediaId(upload.mediaId());
        item.setError(null);
        return upload;
    }

    /** What Google Photos knew about it. Processing puts the file's own location, and mostly its date, over this. */
    private static void describe(Media media, ScanItem item) {
        if (item.getTakenAtSource() == ScanDateSource.TAKEOUT && item.getTakenAt() != null) {
            media.setTakenAt(item.getTakenAt());
            media.setTakenAtSource(TakenAtSource.TAKEOUT);
        }
        media.setLatitude(item.getLatitude());
        media.setLongitude(item.getLongitude());
        media.setDescription(item.getDescription());
        media.setSensitive(item.isSensitive());
    }

    @Override
    public ImportFolderDto listFolders(String path) {
        Path root = properties.importRoot().toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("No import folder is mounted on the server (" + root + ")");
        }
        String relative = path == null ? "" : path.strip().replace('\\', '/');
        Path dir = ImportPaths.resolve(root, root.toString(), relative);
        if (!Files.isDirectory(dir)) {
            throw new ResourceNotFoundException("Folder not found: " + relative);
        }
        List<String> folders;
        try (Stream<Path> children = Files.list(dir)) {
            folders = children.filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> !name.startsWith(".") && !name.equals("@eaDir"))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the folder " + relative);
        }
        String rel = root.relativize(dir).toString().replace('\\', '/');
        String parent = dir.equals(root) ? null
                : (dir.getParent().equals(root) ? "" : root.relativize(dir.getParent()).toString().replace('\\', '/'));
        return new ImportFolderDto(rel, parent, folders);
    }

    private Path localFolder(String requested) {
        Path root = properties.importRoot().toAbsolutePath().normalize();
        String value = requested == null ? "" : requested.strip();
        Path candidate = value.isEmpty() ? root : Path.of(value);
        Path folder = ImportPaths.resolve(root, (candidate.isAbsolute() ? candidate : root.resolve(value)).toString(),
                null);
        if (!Files.isDirectory(folder)) {
            throw new IllegalArgumentException("Folder not found on the server: " + folder);
        }
        return folder;
    }

    private void requireRunningBrowserScan(Scan scan) {
        if (scan.getSource() != ScanSource.BROWSER) {
            throw new IllegalArgumentException("Only browser scans receive files");
        }
        if (scan.getStatus() != ScanStatus.RUNNING) {
            throw new IllegalStateException("This scan has already finished");
        }
    }

    private Page<ScanItem> load(Long id, ScanClassification classification, PageRequest page) {
        return classification == null ? itemRepository.findByScanId(id, page)
                : itemRepository.findByScanIdAndClassification(id, classification, page);
    }

    private List<ScanItemDto> toDtos(Long scanId, List<ScanItem> items) {
        Set<Long> matched = items.stream().map(ScanItem::getMatchedItemId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> paths = matched.isEmpty() ? Map.of()
                : itemRepository.findByScanIdAndIdIn(scanId, matched).stream()
                        .collect(Collectors.toMap(ScanItem::getId, ScanItem::getPath));
        Set<UUID> media = items.stream().map(ScanItem::getMatchedMediaId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Set<UUID> trashed = media.isEmpty() ? Set.of() : Set.copyOf(mediaRepository.findTrashedIds(media));
        return items.stream().map(i -> ScanMapper.toDto(i,
                i.getMatchedItemId() != null ? paths.get(i.getMatchedItemId()) : null,
                i.getMatchedMediaId() != null && trashed.contains(i.getMatchedMediaId()))).toList();
    }

    private ScanResponseDto toDto(Scan scan) {
        Map<ScanClassification, Long> classifications = new EnumMap<>(ScanClassification.class);
        for (ScanClassification c : ScanClassification.values()) {
            classifications.put(c, 0L);
        }
        Map<ImportStatus, Long> imports = new EnumMap<>(ImportStatus.class);
        if (scan.getId() != null) {
            itemRepository.countByClassification(scan.getId())
                    .forEach(row -> classifications.put((ScanClassification) row[0], (Long) row[1]));
            itemRepository.countByImportStatus(scan.getId())
                    .forEach(row -> imports.put((ImportStatus) row[0], (Long) row[1]));
        }
        long newBytes = scan.getId() == null ? 0 : itemRepository.sumSize(scan.getId(), ScanClassification.NEW);
        boolean saved = scan.getId() != null;
        return ScanMapper.toDto(scan, classifications, newBytes, new ScanResponseDto.Imports(
                imports.getOrDefault(ImportStatus.QUEUED, 0L), saved ? itemRepository.countUploading(scan.getId()) : 0,
                imports.getOrDefault(ImportStatus.IMPORTED, 0L),
                saved ? itemRepository.countImportedWithError(scan.getId()) : 0,
                imports.getOrDefault(ImportStatus.FAILED, 0L)),
                saved ? walker.reading(scan.getId()).map(ScanMapper::toDto).orElse(null) : null);
    }

    private void requireScan(Long id) {
        if (!scanRepository.existsById(id)) {
            throw notFound(id);
        }
    }

    /** Quoted when needed; cells that a spreadsheet would run as a formula get a leading apostrophe. */
    static String csv(String value) {
        if (value == null) {
            return "";
        }
        String v = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        return v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")
                ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static ResourceNotFoundException notFound(Long id) {
        return new ResourceNotFoundException("Scan not found with ID: " + id);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
