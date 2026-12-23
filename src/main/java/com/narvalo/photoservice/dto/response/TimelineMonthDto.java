package com.narvalo.photoservice.dto.response;

/**
 * One month of the timeline ({@code month} is {@code yyyy-MM}, household time zone). Passing {@code cursor} to
 * {@code GET /media/days} with the same filters lists from the newest day of that month.
 */
public record TimelineMonthDto(String month, long count, String cursor) {
}
