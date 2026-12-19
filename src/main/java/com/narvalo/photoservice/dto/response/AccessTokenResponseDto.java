package com.narvalo.photoservice.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Returned by login and refresh. The client sends {@code accessToken} as {@code Authorization: Bearer ...} and
 * calls refresh shortly before {@code expiresAt}. The refresh token itself travels only in an HttpOnly cookie.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AccessTokenResponseDto {

    private String accessToken;

    @Builder.Default
    private String tokenType = "Bearer";

    private Instant expiresAt;

    private UserResponseDto user;
}
