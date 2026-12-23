package com.narvalo.photoservice.dto.response;

import java.time.LocalDate;
import java.util.List;

/**
 * One day of the library (household time zone): how many items match, and a sample of them, newest first. The
 * sample is the same on every visit. To list the whole day, call {@code GET /media} with {@code from} and
 * {@code to} set to {@code date}.
 */
public record MediaDayDto(LocalDate date, long count, List<MediaSummaryDto> items) {
}
