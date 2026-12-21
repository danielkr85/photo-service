package com.narvalo.photoservice.dto.response;

import java.util.List;

/** A page of scan items (offset paging: reports are static once a scan finishes). */
public record ScanItemPageDto(List<ScanItemDto> items, int page, int size, long totalItems, int totalPages) {
}
