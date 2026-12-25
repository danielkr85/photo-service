package com.narvalo.photoservice.dto.response;

import java.util.List;

/** The files that belong to photos of a Google Takeout: leave these out of the scan's items. */
public record ScanSidecarsResponseDto(List<String> accepted) {
}
