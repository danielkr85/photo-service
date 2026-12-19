package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;

import java.util.UUID;

/** The library. Every method applies the visibility rules; changes are owner-only. */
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
}
