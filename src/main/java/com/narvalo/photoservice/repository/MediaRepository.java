package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Media access. <strong>Never look media up by id for a user without the visibility rules</strong>: go through
 * {@code MediaAccessGuard}. The plain finders here are for the processing worker and the guard itself.
 */
@Repository
public interface MediaRepository extends JpaRepository<Media, UUID>, JpaSpecificationExecutor<Media> {

    Optional<Media> findBySha256(String sha256);

    @EntityGraph(attributePaths = {"owner", "tags"})
    Optional<Media> findWithOwnerAndTagsById(UUID id);

    boolean existsByOwnerId(Long ownerId);

    /** Abandoned uploads (closed tab, network gone): cleaned up by a scheduled job. */
    @Query("select m from Media m where m.status = :status and m.createdAt < :before")
    List<Media> findStale(@Param("status") MediaStatus status, @Param("before") Instant before);

    @Query("select m.id from Media m where m.deletedAt < :before order by m.deletedAt")
    List<UUID> findIdsTrashedBefore(@Param("before") Instant before);

    /** Locks the row so a restore can't race with the purge. Empty if it was restored or removed meanwhile. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Media m where m.id = :id and m.deletedAt < :before")
    Optional<Media> lockTrashed(@Param("id") UUID id, @Param("before") Instant before);

    @Query("select m.id from Media m where m.id in :ids and m.deletedAt is not null")
    List<UUID> findTrashedIds(@Param("ids") Collection<UUID> ids);

    /** Every photo in the library that has a perceptual hash, for the near-duplicate report. */
    @Query("""
            select new com.narvalo.photoservice.repository.PhotoHash(m.id, m.dhash, m.width, m.height)
              from Media m
             where m.dhash is not null and m.deletedAt is null
               and m.status = com.narvalo.photoservice.entity.MediaStatus.READY
             order by m.takenAt, m.id
            """)
    List<PhotoHash> findPhotoHashes();

    @EntityGraph(attributePaths = {"owner", "tags"})
    List<Media> findWithOwnerAndTagsByIdIn(Collection<UUID> ids);

    long countByIdIn(Collection<UUID> ids);
}
