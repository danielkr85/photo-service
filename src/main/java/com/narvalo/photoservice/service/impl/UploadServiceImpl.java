package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.UploadCompleteRequestDto;
import com.narvalo.photoservice.dto.request.UploadRequestDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.UploadResponseDto;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.exception.DuplicateMediaException;
import com.narvalo.photoservice.processing.JobService;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.security.MediaAccessGuard;
import com.narvalo.photoservice.service.MediaFormats;
import com.narvalo.photoservice.service.MediaService;
import com.narvalo.photoservice.service.UploadService;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UploadServiceImpl implements UploadService {

    /** 16 MiB: large enough to keep part counts low, small enough that a retried part costs little. */
    static final long PART_SIZE = 16L * 1024 * 1024;

    /** Uploads not completed within this time are removed. */
    static final Duration STALE_AFTER = Duration.ofHours(24);

    /** Earliest plausible capture time; older file dates (e.g. 1970 from a reset clock) are ignored. */
    private static final Instant EARLIEST = Instant.parse("1826-01-01T00:00:00Z");

    private final MediaRepository mediaRepository;
    private final UserRepository userRepository;
    private final ObjectStorage storage;
    private final JobService jobService;
    private final MediaAccessGuard guard;
    private final MediaService mediaService;
    private final CurrentUser currentUser;
    private final Clock clock;

    @Override
    @Transactional
    public UploadResponseDto startUpload(UploadRequestDto request) {
        Long userId = currentUser.id();
        MediaFormats.Format format = MediaFormats.detect(request.mimeType(), request.filename())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported file type: photos must be JPEG, PNG, GIF, WebP, HEIC, TIFF or BMP"));

        Media existing = mediaRepository.findBySha256(request.sha256()).orElse(null);
        if (existing != null) {
            if (existing.getStatus() == MediaStatus.UPLOADING && existing.getOwner().getId().equals(userId)) {
                // The caller's own earlier attempt (tab closed, network lost): start over.
                discard(existing);
                mediaRepository.flush();
            } else {
                throw new DuplicateMediaException("This file is already in the library",
                        guard.canSee(existing.getId()) ? existing.getId() : null);
            }
        }

        Instant now = now();
        UUID id = UUID.randomUUID();
        ZonedDateTime utc = now.atZone(ZoneOffset.UTC);
        String key = "originals/%d/%02d/%s.%s".formatted(utc.getYear(), utc.getMonthValue(), id, format.extension());
        String uploadId = storage.createMultipartUpload(key, format.mimeType());

        boolean useFileDate = request.lastModified() != null && request.lastModified().isAfter(EARLIEST)
                && !request.lastModified().isAfter(now);
        mediaRepository.save(Media.builder()
                .id(id)
                .owner(userRepository.getReferenceById(userId))
                .type(format.type())
                .status(MediaStatus.UPLOADING)
                .sha256(request.sha256())
                .sizeBytes(request.size())
                .mimeType(format.mimeType())
                .originalFilename(request.filename().strip())
                .originalKey(key)
                .uploadId(uploadId)
                .takenAt(useFileDate ? request.lastModified().truncatedTo(ChronoUnit.MICROS) : now)
                .takenAtSource(useFileDate ? TakenAtSource.FILE_MTIME : TakenAtSource.UPLOAD)
                .createdAt(now)
                .updatedAt(now)
                .build());

        int partCount = partCount(request.size());
        List<UploadResponseDto.PartUrl> parts = new ArrayList<>(partCount);
        for (int part = 1; part <= partCount; part++) {
            parts.add(new UploadResponseDto.PartUrl(part, storage.presignUploadPart(key, uploadId, part)));
        }
        log.info("Upload {} started by user {} ({} bytes, {} parts)", id, userId, request.size(), partCount);
        return new UploadResponseDto(id, PART_SIZE, parts, storage.uploadUrlsExpireAt());
    }

    @Override
    @Transactional
    public MediaDetailDto completeUpload(UUID mediaId, UploadCompleteRequestDto request) {
        Media media = requireUploading(mediaId);
        int expected = partCount(media.getSizeBytes());
        Set<Integer> numbers = new HashSet<>();
        for (UploadCompleteRequestDto.Part part : request.parts()) {
            if (part.partNumber() > expected || !numbers.add(part.partNumber())) {
                throw new IllegalArgumentException("Parts must be numbered 1 to " + expected + ", each once");
            }
        }
        if (numbers.size() != expected) {
            throw new IllegalArgumentException("Expected " + expected + " parts, got " + numbers.size());
        }

        storage.completeMultipartUpload(media.getOriginalKey(), media.getUploadId(), request.parts().stream()
                .map(p -> new ObjectStorage.CompletedPart(p.partNumber(), p.etag()))
                .toList());
        long stored = storage.size(media.getOriginalKey());
        if (stored != media.getSizeBytes()) {
            // Wrong bytes can't be fixed by retrying /complete: drop the item so the file can be uploaded again.
            discard(media);
            throw new IllegalArgumentException("The uploaded file is " + stored + " bytes, expected "
                    + media.getSizeBytes() + "; please upload it again");
        }

        media.setStatus(MediaStatus.PROCESSING);
        media.setUploadId(null);
        media.setUpdatedAt(now());
        jobService.enqueue(mediaId);
        log.info("Upload {} completed", mediaId);
        mediaRepository.flush();
        return mediaService.getMedia(mediaId);
    }

    @Override
    @Transactional
    public void abortUpload(UUID mediaId) {
        discard(requireUploading(mediaId));
        log.info("Upload {} aborted", mediaId);
    }

    @Override
    @Transactional
    public int cleanupStaleUploads() {
        List<Media> stale = mediaRepository.findStale(MediaStatus.UPLOADING, now().minus(STALE_AFTER));
        stale.forEach(this::discard);
        if (!stale.isEmpty()) {
            log.info("Removed {} abandoned uploads", stale.size());
        }
        return stale.size();
    }

    private Media requireUploading(UUID mediaId) {
        Media media = guard.requireOwner(mediaId);
        if (media.getStatus() != MediaStatus.UPLOADING) {
            throw new IllegalStateException("This upload is already complete");
        }
        return media;
    }

    private void discard(Media media) {
        if (media.getUploadId() != null) {
            storage.abortMultipartUpload(media.getOriginalKey(), media.getUploadId());
        }
        storage.delete(media.getOriginalKey());
        mediaRepository.delete(media);
    }

    private static int partCount(long size) {
        return (int) Math.max(1, (size + PART_SIZE - 1) / PART_SIZE);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
