package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A music file uploaded to an album. {@code uploadId} is set while the browser is still sending it to the bucket. */
@Entity
@Table(name = "album_songs")
@Getter
@Setter
@NoArgsConstructor
public class AlbumSong {

    @Id
    private UUID id;

    @Column(name = "album_id", nullable = false)
    private UUID albumId;

    @Column(name = "filename", nullable = false)
    private String filename;

    @Column(name = "s3_key", nullable = false)
    private String s3Key;

    @Column(name = "mime_type", nullable = false)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "upload_id")
    private String uploadId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Builder
    public AlbumSong(UUID id, UUID albumId, String filename, String s3Key, String mimeType, long sizeBytes,
            String uploadId, Instant createdAt) {
        this.id = id;
        this.albumId = albumId;
        this.filename = filename;
        this.s3Key = s3Key;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.uploadId = uploadId;
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof AlbumSong other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return AlbumSong.class.hashCode();
    }
}
