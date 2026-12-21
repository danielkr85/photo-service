package com.narvalo.photoservice.repository;

import java.util.UUID;

/** What near-duplicate detection needs to know about a photo. */
public record PhotoHash(UUID id, Long dhash, Integer width, Integer height) {
}
