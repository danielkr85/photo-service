package com.narvalo.photoservice.mapper;

import com.narvalo.photoservice.dto.UserThemeDto;
import com.narvalo.photoservice.dto.response.UserResponseDto;
import com.narvalo.photoservice.entity.User;

import java.util.Locale;

/**
 * Mapper for converting User entities to DTOs.
 */
public final class UserMapper {

    private UserMapper() {}

    public static UserResponseDto toResponse(User user) {
        return UserResponseDto.builder()
                .id(user.getId())
                .email(user.getEmail())
                .displayName(user.getDisplayName())
                .role(user.getRole())
                .enabled(user.isEnabled())
                .passwordLogin(user.getPasswordHash() != null)
                .googleLinked(user.getGoogleSubject() != null)
                .linkExpiresAt(user.getLinkExpiresAt())
                .pinSet(user.getPinHash() != null)
                .theme(user.getThemePalette() == null ? null
                        : new UserThemeDto(user.getThemePalette(), user.getThemeBrightness()))
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }

    /** Emails are compared and stored trimmed and lower-cased. */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
