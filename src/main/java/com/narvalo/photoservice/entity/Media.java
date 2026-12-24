package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A photo or video. The original lives in the bucket at {@code originalKey}; derivatives (thumbnail, preview...)
 * are {@link MediaDerivative}s. {@code sha256} of the original is unique: the library never holds the same file twice.
 * <p>
 * Timestamps are {@link Instant}s set by the service from the injected {@code Clock} (no JPA auditing here).
 */
@Entity
@Table(name = "media")
@Getter
@Setter
@NoArgsConstructor
public class Media {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private MediaType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private MediaStatus status;

    @Column(name = "sha256", nullable = false)
    private String sha256;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "mime_type", nullable = false)
    private String mimeType;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "original_key", nullable = false)
    private String originalKey;

    /** The S3 multipart upload id while {@code UPLOADING}; null afterwards. */
    @Column(name = "upload_id")
    private String uploadId;

    @Column(name = "width")
    private Integer width;

    @Column(name = "height")
    private Integer height;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "taken_at", nullable = false)
    private Instant takenAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "taken_at_source", nullable = false)
    private TakenAtSource takenAtSource;

    @Column(name = "camera_make")
    private String cameraMake;

    @Column(name = "camera_model")
    private String cameraModel;

    @Column(name = "lens")
    private String lens;

    @Column(name = "iso")
    private Integer iso;

    @Column(name = "f_number")
    private Double fNumber;

    @Column(name = "exposure_time")
    private String exposureTime;

    @Column(name = "focal_length")
    private Double focalLength;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "title")
    private String title;

    @Column(name = "description")
    private String description;

    @Column(name = "video_codec")
    private String videoCodec;

    @Column(name = "audio_codec")
    private String audioCodec;

    @Column(name = "processing_error")
    private String processingError;

    /** When the item was moved to the trash; null while it is in the library. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Shown as a padlock until the viewer enters their PIN. Set by the owner. */
    @Column(name = "sensitive", nullable = false)
    private boolean sensitive;

    /** Difference hash of the thumbnail (see {@code PerceptualHash}); null for videos and very plain pictures. */
    @Column(name = "dhash")
    private Long dhash;

    @ManyToMany
    @JoinTable(name = "media_tags",
            joinColumns = @JoinColumn(name = "media_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<Tag> tags = new HashSet<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Builder
    public Media(UUID id, User owner, MediaType type, MediaStatus status, String sha256, long sizeBytes,
            String mimeType, String originalFilename, String originalKey, String uploadId, Instant takenAt,
            TakenAtSource takenAtSource, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.owner = owner;
        this.type = type;
        this.status = status;
        this.sha256 = sha256;
        this.sizeBytes = sizeBytes;
        this.mimeType = mimeType;
        this.originalFilename = originalFilename;
        this.originalKey = originalKey;
        this.uploadId = uploadId;
        this.takenAt = takenAt;
        this.takenAtSource = takenAtSource;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Media other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return Media.class.hashCode();
    }
}
