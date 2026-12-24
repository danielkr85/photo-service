package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotBlank;

public record UnlockRequestDto(@NotBlank(message = "PIN is required") String pin) {

    @Override
    public String toString() {
        return "UnlockRequestDto()"; // never print credentials
    }
}
