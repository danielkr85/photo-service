package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.MediaDerivative;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface MediaDerivativeRepository extends JpaRepository<MediaDerivative, Long> {

    List<MediaDerivative> findByMediaIdIn(Collection<UUID> mediaIds);

    /** One kind only (e.g. the thumbnails of a page), rather than every derivative of every item. */
    List<MediaDerivative> findByMediaIdInAndKind(Collection<UUID> mediaIds, DerivativeKind kind);

    List<MediaDerivative> findByMediaIdInAndKindIn(Collection<UUID> mediaIds, Collection<DerivativeKind> kinds);

    List<MediaDerivative> findByMediaId(UUID mediaId);

    void deleteByMediaId(UUID mediaId);

    void deleteByMediaIdAndKind(UUID mediaId, DerivativeKind kind);
}
