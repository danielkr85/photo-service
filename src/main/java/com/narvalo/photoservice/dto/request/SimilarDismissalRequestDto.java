package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** The photos of a "similar photos" group that shouldn't be suggested together again. */
public record SimilarDismissalRequestDto(
        @NotNull(message = "mediaIds is required")
        @Size(min = 2, max = 10_000, message = "Between 2 and 10,000 photos can be discarded together")
        Set<@NotNull UUID> mediaIds) {
}
