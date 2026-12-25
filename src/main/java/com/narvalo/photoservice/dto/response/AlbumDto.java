package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.dto.album.AlbumMusicDto;
import com.narvalo.photoservice.dto.album.AlbumPageDto;
import com.narvalo.photoservice.dto.album.AlbumSiteThemeDto;
import com.narvalo.photoservice.entity.MediaType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An album with everything needed to show it. {@code items} holds the photos and videos on its pages that the caller
 * may see; for callers who can't edit, elements showing anything else are left out of {@code pages}.
 * {@code sharing} is null unless {@code canEdit}.
 */
public record AlbumDto(
        UUID id,
        String title,
        String description,
        String theme,
        AlbumSiteThemeDto siteTheme,
        String ownerName,
        boolean mine,
        boolean canEdit,
        int version,
        List<AlbumPageDto> pages,
        List<Item> items,
        AlbumMusicDto music,
        List<Song> songs,
        Sharing sharing,
        Instant createdAt,
        Instant updatedAt) {

    /**
     * A photo or video on the pages. {@code opened}: the people the album is shared with see it (it belongs to the
     * album's owner, or an admin opened it); otherwise only those who may see the item anyway. {@code ownerName}: whose
     * item it is if not the album owner's, for editors only. {@code locked}: sensitive and not unlocked,
     * all URLs are null. {@code playbackUrl} is also null while the copy for viewers is still being made.
     */
    public record Item(
            UUID id,
            MediaType type,
            Integer width,
            Integer height,
            Long durationMs,
            boolean opened,
            String ownerName,
            boolean sensitive,
            boolean locked,
            String thumbUrl,
            String previewUrl,
            String clipUrl,
            String playbackUrl) { }

    public record Song(UUID id, String filename, long sizeBytes, String url) { }

    public record Sharing(List<AlbumSharingOptionsDto.Option> groups, List<AlbumSharingOptionsDto.Option> users) { }
}
