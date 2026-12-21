package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.Size;

import java.util.List;

/** Imports some NEW items ({@code itemIds}) or all NEW items not imported yet ({@code all}). */
public record ScanImportRequestDto(
        @Size(max = 5000, message = "Import at most 5000 items at a time; use 'all' for more") List<Long> itemIds,
        Boolean all) {

    public boolean importAll() {
        return Boolean.TRUE.equals(all);
    }
}
