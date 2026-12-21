package com.narvalo.photoservice.dto.response;

import com.narvalo.photoservice.entity.JobStatus;

import java.util.List;
import java.util.Map;

/** Jobs of one status, most recently changed first, plus how many there are of each unfinished status. */
public record JobPageDto(List<JobDto> items, int page, int size, long totalItems, int totalPages,
        Map<JobStatus, Long> counts) {
}
