package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;

import java.time.Instant;
import java.util.UUID;

/**
 * A library grid cell. {@code thumbUrl} is a presigned GET URL (null until processed); {@code clipUrl}, for videos,
 * a short silent clip to play while the pointer rests on the cell (null until made); {@code width}/{@code height}
 * are the upright dimensions, for laying out the grid before thumbnails load. {@code purgeAt} is set on trashed items:
 * when they are removed for good. {@code locked}: a {@code sensitive} item the caller hasn't unlocked; its title and
 * URLs are then null.
 */
public record MediaSummaryDto(
        UUID id,
        MediaType type,
        MediaStatus status,
        Instant takenAt,
        Integer width,
        Integer height,
        Long durationMs,
        String title,
        Long ownerId,
        boolean mine,
        boolean sensitive,
        boolean locked,
        String thumbUrl,
        String clipUrl,
        Instant purgeAt) {
}
