package com.narvalo.photoservice.dto.response;

import java.util.List;

/** Days with items, newest first. Pass {@code nextCursor} back as {@code cursor}; null = no older days. */
public record MediaDaysPageDto(List<MediaDayDto> days, String nextCursor) {
}
