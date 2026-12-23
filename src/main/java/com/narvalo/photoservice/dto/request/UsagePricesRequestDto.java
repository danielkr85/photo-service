package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** The prices cost estimates use, in USD; replaces all of them. */
public record UsagePricesRequestDto(
        @NotNull(message = "Storage price is required")
        @PositiveOrZero(message = "Storage price can't be negative")
        @DecimalMax(value = "1000", message = "Storage price looks too high")
        Double storagePerGbMonth,

        @NotNull(message = "Write price is required")
        @PositiveOrZero(message = "Write price can't be negative")
        @DecimalMax(value = "1000", message = "Write price looks too high")
        Double writePer1000,

        @NotNull(message = "Read price is required")
        @PositiveOrZero(message = "Read price can't be negative")
        @DecimalMax(value = "1000", message = "Read price looks too high")
        Double readPer1000,

        @NotNull(message = "Transfer price is required")
        @PositiveOrZero(message = "Transfer price can't be negative")
        @DecimalMax(value = "1000", message = "Transfer price looks too high")
        Double transferOutPerGb,

        @NotNull(message = "Free transfer is required")
        @PositiveOrZero(message = "Free transfer can't be negative")
        @DecimalMax(value = "1000000", message = "Free transfer looks too high")
        Double freeTransferGb) {
}
