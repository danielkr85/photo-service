package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.MediaType;

import java.util.List;
import java.util.Map;

/**
 * How processing is going. {@code averageStageMs}: average milliseconds per stage over the last 24 hours;
 * {@code etaMinutes}: time to finish the queue at the last hour's pace (null when nothing finished in that hour).
 */
public record JobStatsDto(int workers, long pending, long running, long failed, long doneLastHour, long doneLast24h,
        long failedLast24h, List<TypeStats> byType, Map<String, Long> averageStageMs, Long etaMinutes) {

    /** Successful jobs of one media type in the last 24 hours and their average duration. */
    public record TypeStats(MediaType type, long count, long averageMs) { }
}
