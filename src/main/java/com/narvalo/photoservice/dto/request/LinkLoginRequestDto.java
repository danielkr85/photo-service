package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Signing in with a personal link: the secret the link carries. */
public record LinkLoginRequestDto(@NotBlank(message = "token is required") String token) {

    @Override
    public String toString() {
        return "LinkLoginRequestDto()"; // never print the token
    }
}
