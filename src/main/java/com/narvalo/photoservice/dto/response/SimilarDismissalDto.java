package com.narvalo.photoservice.dto.response;

/** A discarded "similar photos" suggestion; deleting it by this id brings the suggestion back. */
public record SimilarDismissalDto(Long id) {
}
