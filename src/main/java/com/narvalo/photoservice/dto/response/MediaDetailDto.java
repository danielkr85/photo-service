package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.TakenAtSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Everything about one item. URLs are presigned GETs valid until {@code urlsExpireAt}; {@code originalUrl} downloads
 * the original under its file name. {@code canEdit} is true for the owner only.
 */
public record MediaDetailDto(
        UUID id,
        MediaType type,
        MediaStatus status,
        Owner owner,
        boolean mine,
        boolean canEdit,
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
        String title,
        String description,
        String processingError,
        List<TagResponseDto> tags,
        String thumbUrl,
        String previewUrl,
        String originalUrl,
        Instant urlsExpireAt,
        Instant createdAt) {

    public record Owner(Long id, String displayName) { }
}
