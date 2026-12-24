package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Chooses or changes the caller's PIN. Changing it takes the current PIN or, if it was forgotten, the account
 * password.
 */
public record PinRequestDto(
        @NotNull(message = "PIN is required")
        @Pattern(regexp = "[0-9]{4,12}", message = "PIN must be 4 to 12 digits")
        String pin,

        String currentPin,

        String password) {

    @Override
    public String toString() {
        return "PinRequestDto()"; // never print credentials
    }
}
