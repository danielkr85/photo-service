package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** One unit of background work on a media item. Claimed by workers with {@code FOR UPDATE SKIP LOCKED}. */
@Entity
@Table(name = "processing_jobs")
@Getter
@Setter
@NoArgsConstructor
public class ProcessingJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "media_id", nullable = false)
    private UUID mediaId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private JobKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private JobStatus status;

    /** Set for IMPORT jobs: the scan item to copy into the bucket. */
    @Column(name = "scan_item_id")
    private Long scanItemId;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "run_after", nullable = false)
    private Instant runAfter;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Builder
    public ProcessingJob(UUID mediaId, JobKind kind, JobStatus status, Instant runAfter, Instant createdAt,
            Long scanItemId) {
        this.mediaId = mediaId;
        this.scanItemId = scanItemId;
        this.kind = kind;
        this.status = status;
        this.runAfter = runAfter;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ProcessingJob other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return ProcessingJob.class.hashCode();
    }
}
