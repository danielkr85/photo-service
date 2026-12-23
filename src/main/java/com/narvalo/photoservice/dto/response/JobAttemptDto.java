package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.AttemptOutcome;

import java.time.Instant;
import java.util.Map;

/**
 * One attempt at a job. {@code stage}: where it failed (or the last stage, when it succeeded); {@code detail}: the
 * tool's command and output or the exception, plus warnings; {@code timings}: milliseconds per stage.
 */
public record JobAttemptDto(int attempt, Instant startedAt, Instant finishedAt, AttemptOutcome outcome, String stage,
        String error, String detail, long durationMs, Map<String, Long> timings, long bytesDownloaded,
        long bytesUploaded) {
}
