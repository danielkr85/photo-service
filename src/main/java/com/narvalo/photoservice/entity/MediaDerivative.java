package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** A file generated from a media original (one per kind), stored at {@code s3Key}. */
@Entity
@Table(name = "media_derivatives")
@Getter
@Setter
@NoArgsConstructor
public class MediaDerivative {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Plain id rather than an association: derivatives are always read in bulk for a set of media ids. */
    @Column(name = "media_id", nullable = false)
    private UUID mediaId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private DerivativeKind kind;

    @Column(name = "s3_key", nullable = false)
    private String s3Key;

    @Column(name = "mime_type", nullable = false)
    private String mimeType;

    @Column(name = "width", nullable = false)
    private int width;

    @Column(name = "height", nullable = false)
    private int height;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Builder
    public MediaDerivative(UUID mediaId, DerivativeKind kind, String s3Key, String mimeType, int width, int height,
            long sizeBytes) {
        this.mediaId = mediaId;
        this.kind = kind;
        this.s3Key = s3Key;
        this.mimeType = mimeType;
        this.width = width;
        this.height = height;
        this.sizeBytes = sizeBytes;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof MediaDerivative other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return MediaDerivative.class.hashCode();
    }
}
