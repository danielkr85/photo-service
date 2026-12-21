package com.narvalo.photoservice.security;

import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.exception.ForbiddenException;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.MediaSpecifications;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Single place that decides who may see or change a media item. Not visible → 404 (existence stays hidden);
 * visible but not the owner → 403.
 */
@Component
@RequiredArgsConstructor
public class MediaAccessGuard {

    private final MediaRepository mediaRepository;
    private final CurrentUser currentUser;

    public boolean canSee(UUID id) {
        return mediaRepository.exists(MediaSpecifications.hasId(id)
                .and(MediaSpecifications.visibleTo(currentUser.id(), currentUser.isAdmin())));
    }

    /** @throws ResourceNotFoundException if the caller may not see the item */
    public Media requireVisible(UUID id) {
        return mediaRepository.findOne(MediaSpecifications.hasId(id)
                        .and(MediaSpecifications.visibleTo(currentUser.id(), currentUser.isAdmin())))
                .orElseThrow(() -> new ResourceNotFoundException("Media not found with ID: " + id));
    }

    /** Trashing and restoring: the owner, or an admin. */
    public Media requireOwnerOrAdmin(UUID id) {
        Media media = requireVisible(id);
        if (!currentUser.isAdmin() && !media.getOwner().getId().equals(currentUser.id())) {
            throw new ForbiddenException("Only the owner or an admin can do this");
        }
        return media;
    }

    /** Owner only, admins included: tags and metadata belong to the owner. */
    public Media requireOwner(UUID id) {
        Media media = requireVisible(id);
        if (!media.getOwner().getId().equals(currentUser.id())) {
            throw new ForbiddenException("Only the owner can change this item");
        }
        return media;
    }
}
