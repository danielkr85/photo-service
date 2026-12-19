package com.narvalo.photoservice.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Finishes an upload: every part's number and the {@code ETag} header S3 returned for it. */
public record UploadCompleteRequestDto(
        @NotEmpty(message = "Parts are required")
        @Size(max = 10_000, message = "At most 10000 parts")
        List<@Valid @NotNull Part> parts) {

    public record Part(
            @NotNull(message = "Part number is required")
            @Min(value = 1, message = "Part numbers start at 1")
            @Max(value = 10_000, message = "Part numbers end at 10000")
            Integer partNumber,

            @NotBlank(message = "ETag is required")
            @Size(max = 200, message = "ETag must be at most 200 characters")
            String etag) {
    }
}
