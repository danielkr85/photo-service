package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.SimilarDismissal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SimilarDismissalRepository extends JpaRepository<SimilarDismissal, Long> {

    /** Every discarded suggestion's photos that aren't in the trash, latest suggestion first. */
    @Query("""
            select new com.narvalo.photoservice.repository.DismissedPhoto(d.id, m.id)
              from SimilarDismissal d join d.mediaIds x join Media m on m.id = x
             where m.deletedAt is null
             order by d.id desc, m.takenAt, m.id
            """)
    List<DismissedPhoto> findDismissedPhotos();
}
