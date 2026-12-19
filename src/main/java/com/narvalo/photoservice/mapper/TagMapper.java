package com.narvalo.photoservice.mapper;

import com.narvalo.photoservice.dto.response.TagResponseDto;
import com.narvalo.photoservice.entity.Tag;
import com.narvalo.photoservice.entity.UserGroup;

import java.util.Comparator;

public final class TagMapper {

    private TagMapper() {}

    public static TagResponseDto toDto(Tag tag) {
        return new TagResponseDto(tag.getId(), tag.getName(), tag.getGroups().stream()
                .sorted(Comparator.comparing(UserGroup::getName, String.CASE_INSENSITIVE_ORDER))
                .map(g -> new TagResponseDto.GroupRef(g.getId(), g.getName()))
                .toList());
    }

    public static final Comparator<Tag> BY_NAME = Comparator.comparing(Tag::getName, String.CASE_INSENSITIVE_ORDER);
}
