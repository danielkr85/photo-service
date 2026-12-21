package com.narvalo.photoservice.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Photos that look alike (resized, re-compressed or lightly edited copies), largest picture first.
 */
public record SimilarPhotosDto(int totalGroups, List<Group> groups) {

    public record Group(List<Photo> photos) { }

    public record Photo(UUID id, String originalFilename, String title, long sizeBytes, String mimeType,
            Integer width, Integer height, Instant takenAt, Long ownerId, String ownerName, String thumbUrl) { }
}
