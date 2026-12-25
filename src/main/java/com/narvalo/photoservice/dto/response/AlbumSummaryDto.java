package com.narvalo.photoservice.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * An album in the list. {@code coverUrl}: the thumbnail of the first item the caller may see (null if there is none);
 * {@code coverColor}: the first page's background. {@code shared}: whether anyone besides owner and admins sees it.
 */
public record AlbumSummaryDto(
        UUID id,
        String title,
        String description,
        String theme,
        String ownerName,
        boolean mine,
        boolean canEdit,
        boolean shared,
        int pageCount,
        String coverColor,
        String coverUrl,
        Instant updatedAt) {
}
