package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.JobKind;
import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Everything about one job, for an admin looking into a failure: the file, where it came from ({@code scanId} and
 * {@code sourcePath} when it was imported by a scan) and every attempt, newest first.
 */
public record JobDetailDto(Long id, JobKind kind, JobStatus status, int attempts, String error, Instant runAfter,
        Instant createdAt, Instant updatedAt, UUID mediaId, String originalFilename, MediaType mediaType,
        String mimeType, long sizeBytes, MediaStatus mediaStatus, String ownerName, boolean inTrash, Long scanId,
        String sourcePath, List<JobAttemptDto> history) {
}
