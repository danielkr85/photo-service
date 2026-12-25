package com.narvalo.photoservice.dto.response;

import java.time.Instant;

/**
 * A new personal sign-in link. {@code token} is its secret: returned only this once, the server keeps just a hash. The
 * client builds the address around it.
 */
public record SignInLinkDto(Long userId, String token, Instant expiresAt) {

    @Override
    public String toString() {
        return "SignInLinkDto(userId=" + userId + ")"; // never print the token
    }
}
