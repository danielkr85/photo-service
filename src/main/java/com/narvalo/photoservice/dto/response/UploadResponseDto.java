package com.narvalo.photoservice.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Where to send the bytes: PUT part {@code n} (bytes {@code (n-1)*partSize} up to {@code n*partSize}) to its URL and
 * keep each response's {@code ETag} header for {@code /complete}.
 */
public record UploadResponseDto(UUID mediaId, long partSize, List<PartUrl> parts, Instant expiresAt) {

    public record PartUrl(int partNumber, String url) { }
}
