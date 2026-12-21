package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.response.SimilarPhotosDto;

/** Near-duplicates: photos that look alike although their files differ. */
public interface SimilarPhotoService {

    /** @param distance how many of the 64 hash bits may differ, 0 (strictest) to 10 */
    SimilarPhotosDto findSimilar(int distance);
}
