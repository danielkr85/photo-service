package com.narvalo.photoservice.repository;

import java.util.UUID;

/** A photo and one of the discarded "similar photos" suggestions it was in. */
public record DismissedPhoto(Long dismissalId, UUID mediaId) {
}
