package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.dto.UserThemeDto;
import com.narvalo.photoservice.entity.UserRole;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * Response DTO for users. Never carries credentials.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserResponseDto {

    private Long id;
    /** Null for people who only use a personal link. */
    private String email;
    private String displayName;
    private UserRole role;
    private boolean enabled;
    /** Whether the user can sign in with a password. */
    private boolean passwordLogin;
    /** Whether a Google account is linked (set on the user's first Google sign-in). */
    private boolean googleLinked;
    /** Until when the user's personal sign-in link works; null without a link. */
    private Instant linkExpiresAt;
    /** Whether the user has chosen a PIN for sensitive items. */
    private boolean pinSet;
    /** The look the user chose for the site; null if they never did. */
    private UserThemeDto theme;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
