package com.narvalo.photoservice.dto.response;

import java.util.List;

/** One page of the library, newest first. Pass {@code nextCursor} back as {@code cursor}; null = last page. */
public record MediaPageDto(List<MediaSummaryDto> items, String nextCursor) {
}
