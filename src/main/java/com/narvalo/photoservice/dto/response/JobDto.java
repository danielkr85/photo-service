package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.JobKind;
import com.narvalo.photoservice.entity.JobStatus;

import java.time.Instant;
import java.util.UUID;

/** One processing job, for the admin overview. {@code runAfter}: when a PENDING job is due. */
public record JobDto(Long id, UUID mediaId, JobKind kind, JobStatus status, int attempts, String error,
        String originalFilename, String ownerName, Instant runAfter, Instant updatedAt) {
}
