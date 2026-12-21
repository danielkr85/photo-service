package com.narvalo.photoservice.processing;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;

/**
 * Background processing of uploads ({@code app.processing.*}).
 *
 * @param enabled      run the poller; tests turn it off and drive {@link ProcessingWorker#drain()} instead
 * @param workers      jobs processed at the same time (video transcodes are CPU heavy: keep it low on small hosts)
 * @param workDir      scratch space for downloaded originals and generated files
 * @param pollInterval how often idle workers look for new jobs
 * @param lockTimeout  how long a claimed job stays locked; a crashed worker's job is retried after this
 * @param maxAttempts  attempts before a job (and its media) is marked FAILED
 * @param defaultZone  time zone for EXIF capture times that carry no offset (most cameras)
 * @param thumbSize    longest edge of grid thumbnails, px
 * @param previewSize  longest edge of viewer previews, px
 * @param ffmpeg       ffmpeg executable (name on the PATH or full path)
 * @param ffprobe      ffprobe executable
 * @param importRoot   the only folder server-side scans may read (mounted read-only at /import in the container)
 * @param trashRetention how long items stay in the trash before they are removed for good
 */
@ConfigurationProperties(prefix = "app.processing")
public record ProcessingProperties(
        boolean enabled,
        int workers,
        Path workDir,
        Duration pollInterval,
        Duration lockTimeout,
        int maxAttempts,
        ZoneId defaultZone,
        int thumbSize,
        int previewSize,
        String ffmpeg,
        String ffprobe,
        Path importRoot,
        Duration trashRetention) {

    public ProcessingProperties {
        workers = workers > 0 ? workers : 2;
        workDir = workDir != null ? workDir : Path.of(System.getProperty("java.io.tmpdir"), "photo-service");
        pollInterval = pollInterval != null ? pollInterval : Duration.ofSeconds(2);
        lockTimeout = lockTimeout != null ? lockTimeout : Duration.ofMinutes(30);
        maxAttempts = maxAttempts > 0 ? maxAttempts : 3;
        defaultZone = defaultZone != null ? defaultZone : ZoneId.systemDefault();
        thumbSize = thumbSize > 0 ? thumbSize : 512;
        previewSize = previewSize > 0 ? previewSize : 2048;
        ffmpeg = ffmpeg != null && !ffmpeg.isBlank() ? ffmpeg : "ffmpeg";
        ffprobe = ffprobe != null && !ffprobe.isBlank() ? ffprobe : "ffprobe";
        importRoot = importRoot != null ? importRoot : Path.of("/import");
        trashRetention = trashRetention != null ? trashRetention : Duration.ofDays(30);
    }
}
