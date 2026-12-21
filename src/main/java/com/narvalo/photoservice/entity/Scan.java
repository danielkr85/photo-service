package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * An admin backfill scan: a walk over a folder or bucket prefix that classifies every file against the library so
 * new ones can be imported and copies can be found (candidates for deletion at the source).
 */
@Entity
@Table(name = "scans")
@Getter
@Setter
@NoArgsConstructor
public class Scan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private ScanSource source;

    @Column(name = "root", nullable = false)
    private String root;

    @Column(name = "s3_bucket")
    private String s3Bucket;

    @Column(name = "s3_prefix")
    private String s3Prefix;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ScanStatus status;

    /** Who imported items will belong to. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_owner_id", nullable = false)
    private User targetOwner;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "files_found", nullable = false)
    private int filesFound;

    @Column(name = "files_processed", nullable = false)
    private int filesProcessed;

    @Column(name = "error")
    private String error;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Builder
    public Scan(ScanSource source, String root, String s3Bucket, String s3Prefix, ScanStatus status, User targetOwner,
            Long createdBy, Instant startedAt) {
        this.source = source;
        this.root = root;
        this.s3Bucket = s3Bucket;
        this.s3Prefix = s3Prefix;
        this.status = status;
        this.targetOwner = targetOwner;
        this.createdBy = createdBy;
        this.startedAt = startedAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Scan other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return Scan.class.hashCode();
    }
}
