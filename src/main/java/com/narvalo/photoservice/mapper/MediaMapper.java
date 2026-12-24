package com.narvalo.photoservice.mapper;

import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaSummaryDto;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.storage.ObjectStorage.PresignedUrl;

import java.time.Duration;
import java.time.Instant;

public final class MediaMapper {

    private MediaMapper() {}

    /** {@code locked}: leaves out everything that shows what a sensitive item is. */
    public static MediaSummaryDto toSummary(Media m, long callerId, boolean locked, PresignedUrl thumb, PresignedUrl clip,
            Duration trashRetention) {
        Long ownerId = m.getOwner().getId();
        return new MediaSummaryDto(m.getId(), m.getType(), m.getStatus(), m.getTakenAt(), m.getWidth(),
                m.getHeight(), m.getDurationMs(), locked ? null : m.getTitle(), ownerId, ownerId == callerId, m.isSensitive(), locked,
                locked ? null : url(thumb), locked ? null : url(clip), purgeAt(m, trashRetention));
    }

    public static MediaDetailDto toDetail(Media m, long callerId, boolean admin, Duration trashRetention,
            PresignedUrl thumb, PresignedUrl preview, PresignedUrl original, PresignedUrl playback) {
        boolean mine = m.getOwner().getId() == callerId;
        Instant expires = java.util.stream.Stream.of(thumb, preview, original, playback).filter(java.util.Objects::nonNull)
                .map(PresignedUrl::expiresAt).min(Instant::compareTo).orElse(null);
        return new MediaDetailDto(m.getId(), m.getType(), m.getStatus(),
                new MediaDetailDto.Owner(m.getOwner().getId(), m.getOwner().getDisplayName()),
                mine, mine && m.getDeletedAt() == null, mine || admin, m.isSensitive(), m.getDeletedAt(), purgeAt(m, trashRetention),
                m.getOriginalFilename(), m.getSizeBytes(), m.getMimeType(), m.getWidth(), m.getHeight(),
                m.getDurationMs(), m.getTakenAt(), m.getTakenAtSource(), m.getCameraMake(), m.getCameraModel(),
                m.getLens(), m.getIso(), m.getFNumber(), m.getExposureTime(), m.getFocalLength(), m.getLatitude(),
                m.getLongitude(), m.getVideoCodec(), m.getAudioCodec(), m.getTitle(), m.getDescription(),
                m.getProcessingError(),
                m.getTags().stream().sorted(TagMapper.BY_NAME).map(TagMapper::toDto).toList(),
                url(thumb), url(preview), url(original), url(playback), expires, m.getCreatedAt());
    }

    private static Instant purgeAt(Media m, Duration trashRetention) {
        return m.getDeletedAt() != null ? m.getDeletedAt().plus(trashRetention) : null;
    }

    private static String url(PresignedUrl url) {
        return url != null ? url.url() : null;
    }
}
