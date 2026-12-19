package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.TagGrantsRequestDto;
import com.narvalo.photoservice.dto.request.TagRequestDto;
import com.narvalo.photoservice.dto.response.TagResponseDto;

import java.util.List;

public interface TagService {

    /** Every tag, sorted by name, with the groups it is shared with. Any user. */
    List<TagResponseDto> getAllTags();

    /** Any user. 409 if the name is taken (case-insensitive). */
    TagResponseDto createTag(TagRequestDto request);

    /** Admin. */
    TagResponseDto renameTag(Long id, TagRequestDto request);

    /** Admin. Removes the tag from every item (which may make items private again). */
    void deleteTag(Long id);

    /** Admin. Replaces the groups the tag shares items with. */
    TagResponseDto setGrants(Long id, TagGrantsRequestDto request);
}
