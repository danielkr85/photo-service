package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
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
}
