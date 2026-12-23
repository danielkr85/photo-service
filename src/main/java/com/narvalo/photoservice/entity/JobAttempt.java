package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;

import java.time.Instant;

/** One attempt at a {@link ProcessingJob}: how it ended, where and why it failed, and how long each stage took. */
@Entity
@Table(name = "job_attempts")
@Getter
@Setter
@NoArgsConstructor
public class JobAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "attempt", nullable = false)
    private int attempt;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at", nullable = false)
    private Instant finishedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false)
    private AttemptOutcome outcome;

    /** Lower-case stage name (download, resize...) where it failed; the last stage when it succeeded. */
    @Column(name = "stage")
    private String stage;

    /** The message users see. */
    @Column(name = "error")
    private String error;

    /** For admins: the tool's command and output, or the exception chain, plus warnings. */
    @Column(name = "detail")
    private String detail;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    /** JSON object of milliseconds per stage, e.g. {"download":1200,"resize":800}. */
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "timings", nullable = false, columnDefinition = "jsonb")
    private String timings;

    @Column(name = "bytes_downloaded", nullable = false)
    private long bytesDownloaded;

    @Column(name = "bytes_uploaded", nullable = false)
    private long bytesUploaded;

    @Builder
    public JobAttempt(Long jobId, int attempt, Instant startedAt, Instant finishedAt, AttemptOutcome outcome,
            String stage, String error, String detail, long durationMs, String timings, long bytesDownloaded,
            long bytesUploaded) {
        this.jobId = jobId;
        this.attempt = attempt;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.outcome = outcome;
        this.stage = stage;
        this.error = error;
        this.detail = detail;
        this.durationMs = durationMs;
        this.timings = timings;
        this.bytesDownloaded = bytesDownloaded;
        this.bytesUploaded = bytesUploaded;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof JobAttempt other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return JobAttempt.class.hashCode();
    }
}
