package com.narvalo.photoservice.mapper;

import com.narvalo.photoservice.dto.response.GroupMemberResponseDto;
import com.narvalo.photoservice.dto.response.GroupResponseDto;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;

import java.util.Comparator;

public final class GroupMapper {

    private GroupMapper() {}

    public static GroupResponseDto toResponse(UserGroup group) {
        return GroupResponseDto.builder()
                .id(group.getId())
                .name(group.getName())
                .description(group.getDescription())
                .members(group.getMembers().stream()
                        .sorted(Comparator.comparing(User::getDisplayName, String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(User::getId))
                        .map(GroupMapper::toMember)
                        .toList())
                .createdAt(group.getCreatedAt())
                .updatedAt(group.getUpdatedAt())
                .build();
    }

    private static GroupMemberResponseDto toMember(User user) {
        return GroupMemberResponseDto.builder()
                .id(user.getId())
                .email(user.getEmail())
                .displayName(user.getDisplayName())
                .build();
    }
}
