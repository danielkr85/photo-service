package com.narvalo.photoservice.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Photos that look alike (resized, re-compressed or lightly edited copies), largest picture first. A {@code locked}
 * one (sensitive, and the caller hasn't entered their PIN) comes without its names, tags and thumbnail.
 */
public record SimilarPhotosDto(int totalGroups, List<Group> groups) {

    /**
     * @param dismissalId set for a discarded suggestion
     * @param mediaIds    every photo of the group; {@code photos} may hold fewer
     */
    public record Group(Long dismissalId, List<UUID> mediaIds, List<Photo> photos) { }

    /** @param day the day it was taken in the household time zone, as the library's date filters take it */
    public record Photo(UUID id, String originalFilename, String title, long sizeBytes, String mimeType,
            Integer width, Integer height, Instant takenAt, LocalDate day, Long ownerId, String ownerName,
            List<PhotoTag> tags, boolean locked, String thumbUrl) { }

    public record PhotoTag(Long id, String name) { }
}
