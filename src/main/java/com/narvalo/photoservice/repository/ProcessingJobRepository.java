package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.dto.response.JobDto;
import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.entity.ProcessingJob;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface ProcessingJobRepository extends JpaRepository<ProcessingJob, Long> {

    /**
     * Atomically claims up to {@code limit} runnable jobs: pending ones that are due, plus running ones whose lock
     * expired (their worker died). Concurrent callers (other threads or instances) skip each other's rows.
     *
     * @return the claimed job ids, now RUNNING and locked until {@code lockedUntil}
     */
    // Not @Modifying: UPDATE ... RETURNING yields rows, so it runs as a result-list query.
    @Query(value = """
            update processing_jobs
               set status = 'RUNNING', attempts = attempts + 1, locked_until = :lockedUntil, updated_at = :now
             where id in (select id from processing_jobs
                           where (status = 'PENDING' and run_after <= :now)
                              or (status = 'RUNNING' and locked_until < :now)
                           order by run_after, id
                           limit :limit
                           for update skip locked)
            returning id
            """, nativeQuery = true)
    List<Long> claim(@Param("now") Instant now, @Param("lockedUntil") Instant lockedUntil,
            @Param("limit") int limit);

    /** Jobs of items in the library; those of trashed items are left out. */
    @Query("""
            select new com.narvalo.photoservice.dto.response.JobDto(j.id, j.mediaId, j.kind, j.status, j.attempts,
                       j.lastError, m.originalFilename, o.displayName, j.runAfter, j.updatedAt)
              from ProcessingJob j join Media m on m.id = j.mediaId join m.owner o
             where j.status = :status and m.deletedAt is null
             order by j.updatedAt desc, j.id desc
            """)
    Page<JobDto> findOverview(@Param("status") JobStatus status, Pageable pageable);

    @Query("""
            select j.status, count(j) from ProcessingJob j join Media m on m.id = j.mediaId
             where j.status <> com.narvalo.photoservice.entity.JobStatus.DONE and m.deletedAt is null
             group by j.status
            """)
    List<Object[]> countUnfinished();

    @Query("""
            select j from ProcessingJob j join Media m on m.id = j.mediaId
             where j.status = com.narvalo.photoservice.entity.JobStatus.FAILED and m.deletedAt is null
            """)
    List<ProcessingJob> findFailed();

    List<ProcessingJob> findByMediaId(UUID mediaId);

    /**
     * One CLIP job for each ready video in the library that has no hover preview, no CLIP job yet (a failed one
     * isn't tried again here; an admin can retry it) and nothing else queued or running.
     *
     * @return how many were queued
     */
    @Modifying
    @Query(value = """
            insert into processing_jobs (media_id, kind, status, attempts, run_after, created_at, updated_at)
            select m.id, 'CLIP', 'PENDING', 0, :now, :now, :now
              from media m
             where m.type = 'VIDEO' and m.status = 'READY' and m.deleted_at is null
               and not exists (select 1 from media_derivatives d where d.media_id = m.id and d.kind = 'CLIP')
               and not exists (select 1 from processing_jobs j where j.media_id = m.id
                                and (j.kind = 'CLIP' or j.status in ('PENDING', 'RUNNING')))
            """, nativeQuery = true)
    int queueMissingClips(@Param("now") Instant now);

    /**
     * One PLAYBACK job for each ready video in an album that has no playback copy and no such job yet.
     *
     * @return how many were queued
     */
    @Modifying
    @Query(value = """
            insert into processing_jobs (media_id, kind, status, attempts, run_after, created_at, updated_at)
            select m.id, 'PLAYBACK', 'PENDING', 0, :now, :now, :now
              from media m
             where m.type = 'VIDEO' and m.status = 'READY' and m.deleted_at is null
               and exists (select 1 from album_items i where i.media_id = m.id)
               and not exists (select 1 from media_derivatives d where d.media_id = m.id and d.kind = 'PLAYBACK')
               and not exists (select 1 from processing_jobs j where j.media_id = m.id and j.kind = 'PLAYBACK')
            """, nativeQuery = true)
    int queueMissingAlbumCopies(@Param("now") Instant now);
}
