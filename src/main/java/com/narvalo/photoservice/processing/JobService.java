package com.narvalo.photoservice.processing;

import com.narvalo.photoservice.dto.response.JobAttemptDto;
import com.narvalo.photoservice.dto.response.JobDetailDto;
import com.narvalo.photoservice.dto.response.JobDto;
import com.narvalo.photoservice.dto.response.JobPageDto;
import com.narvalo.photoservice.dto.response.JobStatsDto;
import com.narvalo.photoservice.entity.AttemptOutcome;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.ImportStatus;
import com.narvalo.photoservice.entity.JobAttempt;
import com.narvalo.photoservice.entity.JobKind;
import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.ProcessingJob;
import com.narvalo.photoservice.entity.Scan;
import com.narvalo.photoservice.entity.ScanItem;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.repository.JobAttemptRepository;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.ProcessingJobRepository;
import com.narvalo.photoservice.repository.ScanItemRepository;
import com.narvalo.photoservice.repository.ScanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Database side of processing: queueing, claiming, finishing and failing jobs. Each method is its own short
 * transaction; the slow work (copies, downloads, ffmpeg, resizing, uploads) happens in {@link MediaProcessor}
 * between them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobService {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_DETAIL = 20_000;

    private final ProcessingJobRepository jobRepository;
    private final JobAttemptRepository attemptRepository;
    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final ScanItemRepository scanItemRepository;
    private final ScanRepository scanRepository;
    private final ProcessingProperties properties;
    private final Clock clock;

    /** What the processor needs to know about a claimed job's media. */
    public record WorkItem(long jobId, JobKind kind, MediaStatus status, UUID mediaId, MediaType type,
            String originalKey, String originalFilename, String mimeType, String sha256, long sizeBytes,
            Long scanItemId) {

        /** Lower-case file extension of the original name, or "". */
        public String extension() {
            int dot = originalFilename.lastIndexOf('.');
            return dot >= 0 ? originalFilename.substring(dot + 1).toLowerCase(java.util.Locale.ROOT) : "";
        }
    }

    /** Where an import reads from: a file below the import root, or an S3 object. */
    public record ImportSource(ScanSource source, String root, String bucket, String path) { }

    /** One generated file, already uploaded to {@code key}. */
    public record GeneratedDerivative(DerivativeKind kind, String key, String mimeType, int width, int height,
            long sizeBytes) { }

    @Transactional
    public void enqueue(UUID mediaId) {
        save(mediaId, JobKind.PROCESS, null);
    }

    @Transactional
    public void enqueueImport(UUID mediaId, long scanItemId) {
        save(mediaId, JobKind.IMPORT, scanItemId);
    }

    @Transactional
    public List<Long> claim(int limit) {
        Instant now = clock.instant();
        return jobRepository.claim(now, now.plus(properties.lockTimeout()), limit);
    }

    /** Empty if the job or its media vanished meanwhile (e.g. the item was deleted). */
    @Transactional
    public Optional<WorkItem> start(long jobId) {
        ProcessingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return Optional.empty();
        }
        Media media = mediaRepository.findById(job.getMediaId()).orElse(null);
        if (media == null) {
            jobRepository.delete(job);
            return Optional.empty();
        }
        // Jobs that add a file to a ready item leave the item as it is.
        if (media.getStatus() != MediaStatus.IMPORTING && job.getKind().changesItem()) {
            media.setStatus(MediaStatus.PROCESSING);
        }
        return Optional.of(new WorkItem(jobId, job.getKind(), media.getStatus(), media.getId(), media.getType(),
                media.getOriginalKey(), media.getOriginalFilename(), media.getMimeType(), media.getSha256(),
                media.getSizeBytes(), job.getScanItemId()));
    }

    public ImportSource importSource(long scanItemId) {
        ScanItem item = scanItemRepository.findById(scanItemId)
                .orElseThrow(() -> new IllegalStateException("The scan item is gone"));
        Scan scan = scanRepository.findById(item.getScanId())
                .orElseThrow(() -> new IllegalStateException("The scan is gone"));
        return new ImportSource(scan.getSource(), scan.getRoot(), scan.getS3Bucket(), item.getPath());
    }

    /** The original is in the bucket now; processing continues in the same job. */
    @Transactional
    public void imported(UUID mediaId) {
        mediaRepository.findById(mediaId).ifPresent(media -> {
            media.setStatus(MediaStatus.PROCESSING);
            media.setUpdatedAt(now());
        });
    }

    /** One file made for an item already in the library: replaces only the derivative of its kind. */
    @Transactional
    public void finishExtra(long jobId, UUID mediaId, GeneratedDerivative made, JobTrace trace) {
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.DONE);
            job.setLockedUntil(null);
            job.setLastError(null);
            job.setUpdatedAt(now());
            record(job, AttemptOutcome.DONE, null, null, trace);
        });
        if (mediaRepository.existsById(mediaId)) {
            derivativeRepository.deleteByMediaIdAndKind(mediaId, made.kind());
            derivativeRepository.flush();
            derivativeRepository.save(MediaDerivative.builder().mediaId(mediaId).kind(made.kind())
                    .s3Key(made.key()).mimeType(made.mimeType()).width(made.width()).height(made.height())
                    .sizeBytes(made.sizeBytes()).build());
        }
    }

    /**
     * Queues a CLIP job for every ready video without a hover preview and with no job of its own waiting, e.g. those
     * processed before hover previews existed. Run at startup; cheap when there are none.
     *
     * @return how many were queued
     */
    @Transactional
    public int queueMissingClips() {
        int queued = jobRepository.queueMissingClips(now());
        if (queued > 0) {
            log.info("Queued {} videos for a hover preview", queued);
        }
        return queued;
    }

    /**
     * Queues a PLAYBACK job for every video in an album that would otherwise play from its original file. Run
     * whenever an album is saved; a job that failed isn't queued again (an admin can retry it).
     */
    @Transactional
    public void queueMissingAlbumCopies() {
        int queued = jobRepository.queueMissingAlbumCopies(now());
        if (queued > 0) {
            log.info("Queued {} album videos for a copy without metadata", queued);
        }
    }

    /** Stores what processing found and made, marks the media READY and the job DONE. */
    @Transactional
    public void finish(long jobId, UUID mediaId, MediaFacts facts, List<GeneratedDerivative> derivatives,
            JobTrace trace) {
        Media media = mediaRepository.findById(mediaId).orElse(null);
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.DONE);
            job.setLockedUntil(null);
            job.setLastError(null);
            job.setUpdatedAt(now());
            record(job, AttemptOutcome.DONE, null, null, trace);
        });
        if (media == null) {
            return; // deleted while processing; its files are cleaned up with it
        }
        apply(media, facts);
        media.setStatus(MediaStatus.READY);
        media.setProcessingError(null);
        media.setUpdatedAt(now());
        derivativeRepository.deleteByMediaId(mediaId);
        derivativeRepository.flush();
        derivativeRepository.saveAll(derivatives.stream().map(d -> MediaDerivative.builder()
                .mediaId(mediaId).kind(d.kind()).s3Key(d.key()).mimeType(d.mimeType())
                .width(d.width()).height(d.height()).sizeBytes(d.sizeBytes()).build()).toList());
        markImported(mediaId, null);
    }

    /**
     * Records a failure. Retryable failures go back to PENDING with a growing delay until {@code maxAttempts};
     * after that, or for permanent failures, the job becomes FAILED. Media whose original made it into the bucket
     * becomes FAILED with the reason shown to users; an import whose copy never happened is removed again and its
     * scan item marked FAILED.
     *
     * Every attempt is recorded with {@code detail} (for admins) and the trace's timings.
     *
     * @return the original's key when a failed import was removed, so the caller can delete a partial copy
     */
    @Transactional
    public Optional<String> fail(long jobId, String reason, String detail, boolean retryable, JobTrace trace) {
        ProcessingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return Optional.empty();
        }
        Instant now = now();
        String message = abbreviate(reason == null || reason.isBlank() ? "Processing failed" : reason, 1000);
        Media media = mediaRepository.findById(job.getMediaId()).orElse(null);
        String file = media != null ? media.getOriginalFilename() : "media " + job.getMediaId();
        String stage = trace != null && trace.stage() != null ? trace.stage().name().toLowerCase(Locale.ROOT) : "start";
        job.setLastError(message);
        job.setLockedUntil(null);
        job.setUpdatedAt(now);
        if (retryable && job.getAttempts() < properties.maxAttempts()) {
            job.setStatus(JobStatus.PENDING);
            job.setRunAfter(now.plus(Duration.ofMinutes((long) job.getAttempts() * job.getAttempts())));
            record(job, AttemptOutcome.RETRY, message, detail, trace);
            log.warn("Job {} ({}) failed at {} (attempt {}), will retry: {}", jobId, file, stage, job.getAttempts(),
                    message);
            return Optional.empty();
        }
        job.setStatus(JobStatus.FAILED);
        log.warn("Job {} ({}, media {}) failed permanently at {}: {}{}", jobId, file, job.getMediaId(), stage, message,
                detail == null ? "" : " | " + oneLine(detail));
        if (!job.getKind().changesItem()) {
            record(job, AttemptOutcome.FAILED, message, detail, trace);
            return Optional.empty(); // the item itself is fine; it just lacks the extra file
        }
        if (media != null && media.getStatus() == MediaStatus.IMPORTING) {
            scanItemRepository.findByImportedMediaIdAndImportStatus(media.getId(), ImportStatus.QUEUED)
                    .forEach(item -> {
                        item.setImportStatus(ImportStatus.FAILED);
                        item.setImportedMediaId(null);
                        item.setError(message);
                    });
            // The job goes with the media (and its attempts with it); the scan item keeps the reason.
            jobRepository.delete(job);
            mediaRepository.delete(media);
            return Optional.of(media.getOriginalKey());
        }
        record(job, AttemptOutcome.FAILED, message, detail, trace);
        if (media != null) {
            media.setStatus(MediaStatus.FAILED);
            media.setProcessingError(message);
            media.setUpdatedAt(now);
            // The original is in the library; only its thumbnails are missing.
            markImported(media.getId(), message);
        }
        return Optional.empty();
    }

    public JobPageDto overview(JobStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > 200) {
            throw new IllegalArgumentException("Page must be 0 or more and size between 1 and 200");
        }
        Page<JobDto> jobs = jobRepository.findOverview(status, PageRequest.of(page, size));
        Map<JobStatus, Long> counts = new EnumMap<>(JobStatus.class);
        for (JobStatus s : List.of(JobStatus.PENDING, JobStatus.RUNNING, JobStatus.FAILED)) {
            counts.put(s, 0L);
        }
        jobRepository.countUnfinished().forEach(row -> counts.put((JobStatus) row[0], (Long) row[1]));
        return new JobPageDto(jobs.getContent(), page, size, jobs.getTotalElements(), jobs.getTotalPages(), counts);
    }

    /** Admin: one job with its file, where it came from and every attempt. */
    public JobDetailDto detail(long jobId) {
        ProcessingJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with ID: " + jobId));
        Media media = mediaRepository.findById(job.getMediaId())
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with ID: " + jobId));
        Optional<ScanItem> item = job.getScanItemId() != null
                ? scanItemRepository.findById(job.getScanItemId())
                : scanItemRepository.findFirstByImportedMediaId(media.getId());
        List<JobAttemptDto> history = attemptRepository.findByJobIdOrderByAttemptDescIdDesc(jobId).stream()
                .map(a -> new JobAttemptDto(a.getAttempt(), a.getStartedAt(), a.getFinishedAt(), a.getOutcome(),
                        a.getStage(), a.getError(), a.getDetail(), a.getDurationMs(), timings(a.getTimings()),
                        a.getBytesDownloaded(), a.getBytesUploaded()))
                .toList();
        return new JobDetailDto(job.getId(), job.getKind(), job.getStatus(), job.getAttempts(), job.getLastError(),
                job.getRunAfter(), job.getCreatedAt(), job.getUpdatedAt(), media.getId(), media.getOriginalFilename(),
                media.getType(), media.getMimeType(), media.getSizeBytes(), media.getStatus(),
                media.getOwner().getDisplayName(), media.getDeletedAt() != null,
                item.map(ScanItem::getScanId).orElse(null), item.map(ScanItem::getPath).orElse(null), history);
    }

    /** Throughput, average time per stage and an estimate of when the queue is done. */
    public JobStatsDto stats() {
        Instant now = clock.instant();
        Map<JobStatus, Long> counts = new EnumMap<>(JobStatus.class);
        jobRepository.countUnfinished().forEach(row -> counts.put((JobStatus) row[0], (Long) row[1]));
        long pending = counts.getOrDefault(JobStatus.PENDING, 0L);
        long running = counts.getOrDefault(JobStatus.RUNNING, 0L);
        Instant dayAgo = now.minus(Duration.ofDays(1));
        long doneLastHour = attemptRepository.countDoneSince(now.minus(Duration.ofHours(1)));
        List<JobStatsDto.TypeStats> byType = attemptRepository.doneByType(dayAgo).stream()
                .map(row -> new JobStatsDto.TypeStats(MediaType.valueOf((String) row[0]),
                        ((Number) row[1]).longValue(), Math.round(((Number) row[2]).doubleValue())))
                .toList();
        Map<String, Long> stages = new LinkedHashMap<>();
        attemptRepository.averageStageMillis(dayAgo).stream()
                .sorted(java.util.Comparator.comparingInt(row -> stageOrder((String) row[0])))
                .forEach(row -> stages.put((String) row[0], Math.round(((Number) row[1]).doubleValue())));
        Long eta = doneLastHour > 0 ? Math.round((pending + running) * 60.0 / doneLastHour) : null;
        return new JobStatsDto(properties.workers(), pending, running, counts.getOrDefault(JobStatus.FAILED, 0L),
                doneLastHour, byType.stream().mapToLong(JobStatsDto.TypeStats::count).sum(),
                attemptRepository.countFailedSince(dayAgo), byType, stages, eta);
    }

    /** Admin: gives a failed job a fresh set of attempts, starting now. */
    @Transactional
    public void retry(long jobId) {
        ProcessingJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found with ID: " + jobId));
        if (job.getStatus() != JobStatus.FAILED) {
            throw new IllegalStateException("Only failed jobs can be retried");
        }
        requeue(job);
        log.info("Job {} queued again by an admin", jobId);
    }

    /** @return how many failed jobs were queued again */
    @Transactional
    public int retryAll() {
        List<ProcessingJob> failed = jobRepository.findFailed();
        failed.forEach(this::requeue);
        log.info("{} failed jobs queued again by an admin", failed.size());
        return failed.size();
    }

    private void requeue(ProcessingJob job) {
        Instant now = now();
        job.setStatus(JobStatus.PENDING);
        job.setAttempts(0);
        job.setRunAfter(now);
        job.setUpdatedAt(now);
        if (!job.getKind().changesItem()) {
            return; // the item stays as it is
        }
        mediaRepository.findById(job.getMediaId()).ifPresent(media -> {
            media.setStatus(MediaStatus.PROCESSING);
            media.setProcessingError(null);
            media.setUpdatedAt(now);
        });
    }

    private void markImported(UUID mediaId, String error) {
        scanItemRepository.findByImportedMediaIdAndImportStatus(mediaId, ImportStatus.QUEUED).forEach(item -> {
            item.setImportStatus(ImportStatus.IMPORTED);
            item.setError(error);
        });
    }

    private void save(UUID mediaId, JobKind kind, Long scanItemId) {
        Instant now = now();
        jobRepository.save(ProcessingJob.builder()
                .mediaId(mediaId).kind(kind).status(JobStatus.PENDING).runAfter(now).createdAt(now)
                .scanItemId(scanItemId)
                .build());
    }

    /**
     * Google Photos has another day than the file: someone corrected it there (a scanned print, a camera with the
     * wrong date). Less than a day apart is only a time zone the file doesn't mention.
     */
    private static boolean corrected(Media media, Instant fromFile) {
        return media.getTakenAtSource() == TakenAtSource.TAKEOUT
                && Duration.between(media.getTakenAt(), fromFile).abs().compareTo(Duration.ofDays(1)) > 0;
    }

    private void apply(Media media, MediaFacts f) {
        if (f.takenAt() != null && media.getTakenAtSource() != TakenAtSource.MANUAL
                && !corrected(media, f.takenAt())) {
            media.setTakenAt(f.takenAt().truncatedTo(ChronoUnit.MICROS));
            media.setTakenAtSource(TakenAtSource.EXIF);
        }
        media.setWidth(f.width());
        media.setHeight(f.height());
        media.setDurationMs(f.durationMs());
        media.setCameraMake(f.cameraMake());
        media.setCameraModel(f.cameraModel());
        media.setLens(f.lens());
        media.setIso(f.iso());
        media.setFNumber(f.fNumber());
        media.setExposureTime(f.exposureTime());
        media.setFocalLength(f.focalLength());
        if (f.latitude() != null && f.longitude() != null) { // else keep what an import knew
            media.setLatitude(f.latitude());
            media.setLongitude(f.longitude());
        }
        media.setVideoCodec(f.videoCodec());
        media.setAudioCodec(f.audioCodec());
        media.setDhash(f.dhash());
    }

    private void record(ProcessingJob job, AttemptOutcome outcome, String error, String detail, JobTrace trace) {
        if (trace == null) {
            return;
        }
        trace.endStage();
        StringBuilder text = new StringBuilder(detail == null ? "" : detail);
        if (!trace.notes().isEmpty()) {
            text.append(text.isEmpty() ? "" : "\n\n").append("Warnings:\n").append(String.join("\n", trace.notes()));
        }
        attemptRepository.save(JobAttempt.builder()
                .jobId(job.getId())
                .attempt(Math.max(1, job.getAttempts()))
                .startedAt(trace.startedAt().truncatedTo(ChronoUnit.MICROS))
                .finishedAt(now())
                .outcome(outcome)
                .stage(trace.stage() != null ? trace.stage().name().toLowerCase(Locale.ROOT) : null)
                .error(error)
                .detail(text.isEmpty() ? null : abbreviate(text.toString(), MAX_DETAIL))
                .durationMs(trace.totalMillis())
                .timings(JSON.writeValueAsString(trace.timings()))
                .bytesDownloaded(trace.bytesDownloaded())
                .bytesUploaded(trace.bytesUploaded())
                .build());
    }

    private static Map<String, Long> timings(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Map<String, Long> parsed = JSON.readValue(json, new TypeReference<Map<String, Long>>() { });
        Map<String, Long> ordered = new LinkedHashMap<>();
        parsed.entrySet().stream().sorted(java.util.Comparator.comparingInt(e -> stageOrder(e.getKey())))
                .forEach(e -> ordered.put(e.getKey(), e.getValue()));
        return ordered;
    }

    /** jsonb doesn't keep key order: sort stage names back into processing order. */
    private static int stageOrder(String stage) {
        try {
            return JobTrace.Stage.valueOf(stage.toUpperCase(Locale.ROOT)).ordinal();
        } catch (IllegalArgumentException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static String oneLine(String text) {
        return abbreviate(text.strip().replaceAll("\\s+", " "), 600);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String abbreviate(String text, int max) {
        return text.length() > max ? text.substring(0, max - 1) + "…" : text;
    }
}
