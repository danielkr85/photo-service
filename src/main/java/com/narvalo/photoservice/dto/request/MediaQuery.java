package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.entity.MediaType;

import java.time.LocalDate;
import java.util.List;

/**
 * Library filters ({@code GET /media} query parameters). All optional and combined with AND.
 *
 * @param from     taken on or after this day (household time zone)
 * @param to       taken on or before this day
 * @param tagIds   items carrying any ({@code tagMode=any}, default) or all ({@code all}) of these tags
 * @param owner    {@code me}, {@code others}, or a user id
 * @param untagged only items with no tags at all (private ones)
 * @param q        text in title, description or file name
 * @param camera   exact camera model
 * @param hasLocation only items with GPS coordinates
 * @param sensitive only items marked as sensitive
 * @param trash    list the trash instead of the library: the caller's own trashed items (admins: everyone's)
 */
public record MediaQuery(
        String cursor,
        int size,
        MediaType type,
        LocalDate from,
        LocalDate to,
        List<Long> tagIds,
        String tagMode,
        String owner,
        boolean untagged,
        String q,
        String camera,
        boolean hasLocation,
        boolean sensitive,
        boolean trash) {
}
