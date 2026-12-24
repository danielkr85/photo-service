package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaFacetsDto;
import com.narvalo.photoservice.dto.response.MediaDaysPageDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;
import com.narvalo.photoservice.dto.response.MediaSummaryDto;
import com.narvalo.photoservice.dto.response.TimelineMonthDto;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The library. Every method applies the visibility rules; changes are owner-only unless noted. */
public interface MediaService {

    MediaPageDto listMedia(MediaQuery query);

    /**
     * The library a day at a time: per day the number of matching items and a stable sample of {@code sample}
     * of them. {@code query.cursor()} is a day ({@code yyyy-MM-dd}): only older days are listed.
     */
    MediaDaysPageDto listDays(MediaQuery query, int days, int sample);

    /** Current summaries of the given items the caller can see (others are left out), e.g. to refresh statuses. */
    List<MediaSummaryDto> summaries(List<UUID> ids);

    /**
     * The ids of every item that {@link #listMedia} would list for these filters and that the caller owns (so may
     * tag), newest first. Cursor and size are ignored.
     */
    List<UUID> ownIds(MediaQuery query);

    /** 404 if not visible, 423 if sensitive and not unlocked (so do all methods returning a {@link MediaDetailDto}). */
    MediaDetailDto getMedia(UUID id);

    /** 404 if not visible, 403 if not the owner. */
    MediaDetailDto updateMedia(UUID id, MediaUpdateRequestDto request);

    /** Replaces the item's tags. 404 if not visible, 403 if not the owner, 404 for an unknown tag. */
    MediaDetailDto setTags(UUID id, MediaTagsRequestDto request);

    /** All-or-nothing over many items; same rules as {@link #setTags}. */
    BulkTagsResponseDto bulkTags(BulkTagsRequestDto request);

    /**
     * Marks items as sensitive or not; owner only, all-or-nothing. Marking takes a PIN (400 without one, or the
     * items couldn't be opened again); unmarking reveals them, so the caller must have unlocked (423).
     *
     * @return how many changed
     */
    int setSensitive(Set<UUID> ids, boolean sensitive);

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
