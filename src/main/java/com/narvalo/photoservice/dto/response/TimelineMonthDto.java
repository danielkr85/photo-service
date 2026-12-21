package com.narvalo.photoservice.dto.response;

/**
 * One month of the timeline ({@code month} is {@code yyyy-MM}, household time zone). Passing {@code cursor} to
 * {@code GET /media} with the same filters lists from the newest item of that month.
 */
public record TimelineMonthDto(String month, long count, String cursor) {
}
