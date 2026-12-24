package com.narvalo.photoservice.dto.response;

import java.time.Instant;

/** Send {@code unlockToken} in the {@code X-Unlock-Token} header to see sensitive items until {@code expiresAt}. */
public record UnlockResponseDto(String unlockToken, Instant expiresAt) {
}
