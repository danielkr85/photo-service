package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.AlbumCreateRequestDto;
import com.narvalo.photoservice.dto.request.AlbumGuestRequestDto;
import com.narvalo.photoservice.dto.request.AlbumOpenItemsRequestDto;
import com.narvalo.photoservice.dto.request.AlbumSharingRequestDto;
import com.narvalo.photoservice.dto.request.AlbumSongRequestDto;
import com.narvalo.photoservice.dto.request.AlbumUpdateRequestDto;
import com.narvalo.photoservice.dto.request.UploadCompleteRequestDto;
import com.narvalo.photoservice.dto.response.AlbumDto;
import com.narvalo.photoservice.dto.response.AlbumGuestDto;
import com.narvalo.photoservice.dto.response.AlbumSharingOptionsDto;
import com.narvalo.photoservice.dto.response.AlbumSongUploadDto;
import com.narvalo.photoservice.dto.response.AlbumSummaryDto;

import java.util.List;
import java.util.UUID;

/**
 * Themed albums. Seen by the owner, admins and whoever they are shared with (404 for others); changed and shared by
 * admins and by the owner while they may create albums (403 for others).
 * <p>
 * Sharing an album opens its photos and videos to the people it is shared with, inside the album only and never as
 * original files, but only those belonging to the album's <em>owner</em>: nobody can pass on somebody else's items.
 */
public interface AlbumService {

    /** Every album the caller may see, latest change first. */
    List<AlbumSummaryDto> listAlbums();

    AlbumDto getAlbum(UUID id);

    AlbumDto createAlbum(AlbumCreateRequestDto request);

    /**
     * @throws com.narvalo.photoservice.exception.DuplicateResourceException if the album changed since
     *         {@code request.version()}
     */
    AlbumDto updateAlbum(UUID id, AlbumUpdateRequestDto request);

    void deleteAlbum(UUID id);

    AlbumSharingOptionsDto sharingOptions();

    AlbumDto setSharing(UUID id, AlbumSharingRequestDto request);

    /** Shares the album with someone new, who gets an albums-only account and a personal sign-in link. For admins. */
    AlbumGuestDto addGuest(UUID id, AlbumGuestRequestDto request);

    /**
     * Shows items of other owners to everyone the album is shared with, in this album only, or no longer. For admins.
     *
     * @throws com.narvalo.photoservice.exception.ResourceNotFoundException if an item isn't in the album as last saved
     */
    AlbumDto openItems(UUID id, AlbumOpenItemsRequestDto request);

    AlbumSongUploadDto startSong(UUID id, AlbumSongRequestDto request);

    AlbumDto completeSong(UUID id, UUID songId, UploadCompleteRequestDto request);

    /** Removes a song, or gives up its upload. */
    AlbumDto deleteSong(UUID id, UUID songId);

    /** Removes songs whose upload was started a day ago and never finished. */
    int cleanupStaleSongs();
}
