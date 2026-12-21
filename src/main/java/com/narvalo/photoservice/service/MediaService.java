package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaFacetsDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;
import com.narvalo.photoservice.dto.response.TimelineMonthDto;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The library. Every method applies the visibility rules; changes are owner-only unless noted. */
public interface MediaService {

    MediaPageDto listMedia(MediaQuery query);

    /** 404 if not visible. */
    MediaDetailDto getMedia(UUID id);

    /** 404 if not visible, 403 if not the owner. */
    MediaDetailDto updateMedia(UUID id, MediaUpdateRequestDto request);

    /** Replaces the item's tags. 404 if not visible, 403 if not the owner, 404 for an unknown tag. */
    MediaDetailDto setTags(UUID id, MediaTagsRequestDto request);

    /** All-or-nothing over many items; same rules as {@link #setTags}. */
    BulkTagsResponseDto bulkTags(BulkTagsRequestDto request);

    /** Items per month for the same filters as {@link #listMedia} (cursor and size are ignored). */
    List<TimelineMonthDto> timeline(MediaQuery query);

    MediaFacetsDto facets();

    /** Owner or admin; all-or-nothing. Already trashed items stay as they are. Returns how many were moved. */
    int trash(Set<UUID> ids);

    /** Owner or admin; all-or-nothing. Returns how many were restored. */
    int restore(Set<UUID> ids);

    /** Admin: gives the item, with its tags, to another user. */
    MediaDetailDto transferOwnership(UUID id, Long ownerId);
}
