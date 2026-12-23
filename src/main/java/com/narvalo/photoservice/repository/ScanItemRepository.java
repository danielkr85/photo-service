package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.ImportStatus;
import com.narvalo.photoservice.entity.ScanClassification;
import com.narvalo.photoservice.entity.ScanItem;
import com.narvalo.photoservice.entity.ScanSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ScanItemRepository extends JpaRepository<ScanItem, Long> {

    Page<ScanItem> findByScanId(Long scanId, Pageable pageable);

    Page<ScanItem> findByScanIdAndClassification(Long scanId, ScanClassification classification, Pageable pageable);

    List<ScanItem> findByScanIdAndIdIn(Long scanId, Collection<Long> ids);

    List<ScanItem> findByScanIdAndClassificationAndImportStatusIn(Long scanId, ScanClassification classification,
            Collection<ImportStatus> statuses);

    /** The first NEW item of the scan with this content (later ones are DUPLICATE_IN_SCAN). */
    Optional<ScanItem> findFirstByScanIdAndSha256AndClassificationOrderByIdAsc(Long scanId, String sha256,
            ScanClassification classification);

    List<ScanItem> findByImportedMediaIdAndImportStatus(UUID mediaId, ImportStatus status);

    /** The scan item a media item was imported from, if any. */
    Optional<ScanItem> findFirstByImportedMediaId(UUID mediaId);

    boolean existsByImportedMediaIdAndImportStatus(UUID mediaId, ImportStatus status);

    boolean existsByScanIdAndImportStatus(Long scanId, ImportStatus status);

    @Query("select i.classification, count(i) from ScanItem i where i.scanId = :scanId group by i.classification")
    List<Object[]> countByClassification(@Param("scanId") Long scanId);

    @Query("select i.importStatus, count(i) from ScanItem i where i.scanId = :scanId group by i.importStatus")
    List<Object[]> countByImportStatus(@Param("scanId") Long scanId);

    /** Queued items whose file the browser hasn't finished uploading. */
    @Query("""
            select count(i) from ScanItem i join Media m on m.id = i.importedMediaId
             where i.scanId = :scanId and i.importStatus = com.narvalo.photoservice.entity.ImportStatus.QUEUED
               and m.status = com.narvalo.photoservice.entity.MediaStatus.UPLOADING
            """)
    long countUploading(@Param("scanId") Long scanId);

    /** Imported items whose processing failed (they carry the reason). */
    @Query("select count(i) from ScanItem i where i.scanId = :scanId"
            + " and i.importStatus = com.narvalo.photoservice.entity.ImportStatus.IMPORTED and i.error is not null")
    long countImportedWithError(@Param("scanId") Long scanId);

    @Query("select coalesce(sum(i.sizeBytes), 0) from ScanItem i where i.scanId = :scanId and i.classification = :c")
    long sumSize(@Param("scanId") Long scanId, @Param("c") ScanClassification classification);

    /**
     * The hash recorded for the same file by an earlier scan of the same place, so re-scans don't read every file
     * again. "Same file" = same location key, path, size and modification time.
     */
    @Query("""
            select i.sha256 from ScanItem i, Scan s
             where s.id = i.scanId and s.source = :source and s.id <> :scanId
               and ((s.source = 'S3' and s.s3Bucket = :location) or (s.source <> 'S3' and s.root = :location))
               and i.path = :path and i.sizeBytes = :size and i.lastModified = :lastModified
               and i.sha256 is not null
             order by i.id desc
             limit 1
            """)
    Optional<String> findKnownHash(@Param("scanId") Long scanId, @Param("source") ScanSource source,
            @Param("location") String location, @Param("path") String path, @Param("size") long size,
            @Param("lastModified") Instant lastModified);

    /** An upload for a scan item was abandoned: the item can be imported again. */
    @Modifying
    @Query("""
            update ScanItem i set i.importStatus = 'NONE', i.importedMediaId = null
             where i.importedMediaId = :mediaId and i.importStatus = 'QUEUED'
            """)
    int resetImport(@Param("mediaId") UUID mediaId);
}
