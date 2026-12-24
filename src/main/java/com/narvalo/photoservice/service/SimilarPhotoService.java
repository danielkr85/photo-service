package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.response.SimilarDismissalDto;
import com.narvalo.photoservice.dto.response.SimilarPhotosDto;

import java.util.Set;
import java.util.UUID;

/** Near-duplicates: photos that look alike although their files differ. */
public interface SimilarPhotoService {

    /**
     * Leaves out what was discarded with {@link #dismiss}.
     *
     * @param distance how many of the 64 hash bits may differ, 0 (strictest) to 10
     */
    SimilarPhotosDto findSimilar(int distance);

    /** Discards a suggestion: these photos no longer count as alike, at any distance. */
    SimilarDismissalDto dismiss(Set<UUID> mediaIds);

    /** Discarded suggestions, latest first, without those that have fewer than two photos left. */
    SimilarPhotosDto findDismissed();

    /** Lets a discarded suggestion come back. */
    void undismiss(Long dismissalId);
}
