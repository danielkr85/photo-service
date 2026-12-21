package com.narvalo.photoservice.dto.response;

/**
 * Result of an import request: {@code queued} items will be copied and processed; {@code skipped} were not NEW,
 * already imported or queued, or meanwhile entered the library (those become IN_LIBRARY).
 */
public record ScanImportResponseDto(int queued, int skipped) {
}
