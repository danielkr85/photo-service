package com.narvalo.photoservice.processing;

import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.JobKind;
import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.ProcessingJob;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.ProcessingJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Database side of processing: queueing, claiming, finishing and failing jobs. Each method is its own short
 * transaction; the slow work (downloads, resizing, uploads) happens in {@link MediaProcessor} between them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobService {

    private final ProcessingJobRepository jobRepository;
    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final ProcessingProperties properties;
    private final Clock clock;

    /** What the processor needs to know about a claimed job's media. */
    public record WorkItem(long jobId, int attempt, UUID mediaId, MediaType type, String originalKey, String mimeType,
            String sha256, long sizeBytes, TakenAtSource takenAtSource) { }

    /** One generated file, already uploaded to {@code key}. */
    public record GeneratedDerivative(DerivativeKind kind, String key, String mimeType, int width, int height,
            long sizeBytes) { }

    @Transactional
    public void enqueue(UUID mediaId) {
        Instant now = clock.instant();
        jobRepository.save(ProcessingJob.builder()
                .mediaId(mediaId).kind(JobKind.PROCESS).status(JobStatus.PENDING).runAfter(now).createdAt(now)
                .build());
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
        media.setStatus(MediaStatus.PROCESSING);
        return Optional.of(new WorkItem(jobId, job.getAttempts(), media.getId(), media.getType(),
                media.getOriginalKey(), media.getMimeType(), media.getSha256(), media.getSizeBytes(),
                media.getTakenAtSource()));
    }

    /** Stores what processing found and made, marks the media READY and the job DONE. */
    @Transactional
    public void finish(long jobId, UUID mediaId, PhotoMetadata metadata, Integer width, Integer height,
            List<GeneratedDerivative> derivatives) {
        Media media = mediaRepository.findById(mediaId).orElse(null);
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.DONE);
            job.setLockedUntil(null);
            job.setLastError(null);
            job.setUpdatedAt(clock.instant());
        });
        if (media == null) {
            return; // deleted while processing; its files are cleaned up with it
        }
        apply(media, metadata);
        media.setWidth(width);
        media.setHeight(height);
        media.setStatus(MediaStatus.READY);
        media.setProcessingError(null);
        media.setUpdatedAt(clock.instant());
        derivativeRepository.deleteByMediaId(mediaId);
        derivativeRepository.flush();
        derivativeRepository.saveAll(derivatives.stream().map(d -> MediaDerivative.builder()
                .mediaId(mediaId).kind(d.kind()).s3Key(d.key()).mimeType(d.mimeType())
                .width(d.width()).height(d.height()).sizeBytes(d.sizeBytes()).build()).toList());
        log.info("Media {} processed ({} derivatives)", mediaId, derivatives.size());
    }

    /**
     * Records a failure. Retryable failures go back to PENDING with a growing delay until {@code maxAttempts};
     * after that, or for permanent failures, the job and its media become FAILED with the reason shown to users.
     */
    @Transactional
    public void fail(long jobId, String reason, boolean retryable) {
        ProcessingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        Instant now = clock.instant();
        String message = abbreviate(reason == null || reason.isBlank() ? "Processing failed" : reason, 1000);
        job.setLastError(message);
        job.setLockedUntil(null);
        job.setUpdatedAt(now);
        if (retryable && job.getAttempts() < properties.maxAttempts()) {
            job.setStatus(JobStatus.PENDING);
            job.setRunAfter(now.plus(Duration.ofMinutes((long) job.getAttempts() * job.getAttempts())));
            log.warn("Job {} for media {} failed (attempt {}), will retry: {}", jobId, job.getMediaId(),
                    job.getAttempts(), message);
            return;
        }
        job.setStatus(JobStatus.FAILED);
        mediaRepository.findById(job.getMediaId()).ifPresent(media -> {
            media.setStatus(MediaStatus.FAILED);
            media.setProcessingError(message);
            media.setUpdatedAt(now);
        });
        log.warn("Job {} for media {} failed permanently: {}", jobId, job.getMediaId(), message);
    }

    private void apply(Media media, PhotoMetadata m) {
        if (m.takenAt() != null) {
            media.setTakenAt(m.takenAt());
            media.setTakenAtSource(TakenAtSource.EXIF);
        }
        media.setCameraMake(m.cameraMake());
        media.setCameraModel(m.cameraModel());
        media.setLens(m.lens());
        media.setIso(m.iso());
        media.setFNumber(m.fNumber());
        media.setExposureTime(m.exposureTime());
        media.setFocalLength(m.focalLength());
        media.setLatitude(m.latitude());
        media.setLongitude(m.longitude());
    }

    private static String abbreviate(String text, int max) {
        return text.length() > max ? text.substring(0, max - 1) + "…" : text;
    }
}
