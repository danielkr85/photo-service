package com.narvalo.photoservice.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Where to send a song's bytes; works like {@link UploadResponseDto}. */
public record AlbumSongUploadDto(UUID songId, long partSize, List<UploadResponseDto.PartUrl> parts,
        Instant expiresAt) {
}
