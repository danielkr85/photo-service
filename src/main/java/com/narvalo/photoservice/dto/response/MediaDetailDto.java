package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.TakenAtSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Everything about one item. URLs are presigned GETs valid until {@code urlsExpireAt}; {@code originalUrl} downloads
 * the original under its file name; {@code playbackUrl} (READY videos only) streams a browser-playable version:
 * the H.264 copy if one was made, else the original. {@code canEdit} is true for the owner only (never in
 * the trash), {@code canTrash} for the owner and admins. {@code purgeAt}: set while the item is in the trash.
 * Sensitive items the caller hasn't unlocked never get this far (423).
 */
public record MediaDetailDto(
        UUID id,
        MediaType type,
        MediaStatus status,
        Owner owner,
        boolean mine,
        boolean canEdit,
        boolean canTrash,
        boolean sensitive,
        Instant deletedAt,
        Instant purgeAt,
        String originalFilename,
        long sizeBytes,
        String mimeType,
        Integer width,
        Integer height,
        Long durationMs,
        Instant takenAt,
        TakenAtSource takenAtSource,
        String cameraMake,
        String cameraModel,
        String lens,
        Integer iso,
        Double fNumber,
        String exposureTime,
        Double focalLength,
        Double latitude,
        Double longitude,
        String videoCodec,
        String audioCodec,
        String title,
        String description,
        String processingError,
        List<TagResponseDto> tags,
        String thumbUrl,
        String previewUrl,
        String originalUrl,
        String playbackUrl,
        Instant urlsExpireAt,
        Instant createdAt) {

    public record Owner(Long id, String displayName) { }
}
