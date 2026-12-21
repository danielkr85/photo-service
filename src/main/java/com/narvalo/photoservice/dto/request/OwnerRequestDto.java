package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;

/** The user an item is transferred to. */
public record OwnerRequestDto(@NotNull(message = "Owner is required") Long ownerId) {
}
