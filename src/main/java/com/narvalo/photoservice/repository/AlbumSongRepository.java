package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.AlbumSong;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AlbumSongRepository extends JpaRepository<AlbumSong, UUID> {

    List<AlbumSong> findByAlbumIdOrderByCreatedAtAscIdAsc(UUID albumId);

    Optional<AlbumSong> findByIdAndAlbumId(UUID id, UUID albumId);

    /** Uploads never finished. */
    List<AlbumSong> findByUploadIdIsNotNullAndCreatedAtBefore(Instant before);
}
