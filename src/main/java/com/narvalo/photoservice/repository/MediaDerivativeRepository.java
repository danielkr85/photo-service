package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.MediaDerivative;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface MediaDerivativeRepository extends JpaRepository<MediaDerivative, Long> {

    List<MediaDerivative> findByMediaIdIn(Collection<UUID> mediaIds);

    List<MediaDerivative> findByMediaId(UUID mediaId);

    void deleteByMediaId(UUID mediaId);
}
