package com.narvalo.photoservice.processing;

import com.narvalo.photoservice.service.AlbumService;
import com.narvalo.photoservice.service.UploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Periodic housekeeping. */
@Slf4j
@Component
@RequiredArgsConstructor
public class MaintenanceScheduler {

    private final UploadService uploadService;
    private final AlbumService albumService;
    private final TrashPurger trashPurger;
    private final ProcessingProperties properties;

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void removeAbandonedUploads() {
        if (!properties.enabled()) {
            return;
        }
        try {
            uploadService.cleanupStaleUploads();
            albumService.cleanupStaleSongs();
        } catch (RuntimeException e) {
            log.warn("Abandoned-upload cleanup failed: {}", e.getMessage());
        }
    }

    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT1H")
    public void purgeTrash() {
        if (!properties.enabled()) {
            return;
        }
        try {
            trashPurger.purgeExpired();
        } catch (RuntimeException e) {
            log.warn("Trash purge failed: {}", e.getMessage());
        }
    }
}
