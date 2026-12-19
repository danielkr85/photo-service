package com.narvalo.photoservice.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Consistent error body returned by {@link com.narvalo.photoservice.exception.GlobalExceptionHandler}.
 * {@code fields} is only present for validation errors.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ErrorResponseDto {

    private LocalDateTime timestamp;
    private int status;
    private String error;
    private String message;
    private String path;
    private List<FieldErrorDto> fields;
    /** Only on a 409 for an upload whose file is already in the library, and only if the caller can see it. */
    private java.util.UUID existingMediaId;

    public record FieldErrorDto(String field, String message) { }
}
