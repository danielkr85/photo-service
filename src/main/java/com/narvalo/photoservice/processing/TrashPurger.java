package com.narvalo.photoservice.processing;

import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Removes items for good once they have been in the trash for the retention period. Files go first and the row last,
 * in one locked transaction per item: if storage fails half-way the item stays in the trash and is tried again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TrashPurger {

    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final ObjectStorage storage;
    private final ProcessingProperties properties;
    private final TransactionTemplate transaction;
    private final Clock clock;

    /** @return how many items were removed */
    public int purgeExpired() {
        Instant before = clock.instant().minus(properties.trashRetention());
        List<UUID> expired = mediaRepository.findIdsTrashedBefore(before);
        int purged = 0;
        for (UUID id : expired) {
            try {
                if (Boolean.TRUE.equals(transaction.execute(status -> purge(id, before)))) {
                    purged++;
                }
            } catch (RuntimeException e) {
                log.warn("Could not purge media {}, will retry: {}", id, e.getMessage());
            }
        }
        if (purged > 0) {
            log.info("Removed {} items from the trash for good", purged);
        }
        return purged;
    }

    private boolean purge(UUID id, Instant before) {
        Media media = mediaRepository.lockTrashed(id, before).orElse(null);
        if (media == null) {
            return false; // restored meanwhile
        }
        derivativeRepository.findByMediaId(id).stream().map(MediaDerivative::getS3Key).forEach(storage::delete);
        storage.delete(media.getOriginalKey());
        mediaRepository.delete(media);
        return true;
    }
}
