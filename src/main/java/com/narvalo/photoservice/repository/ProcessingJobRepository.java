package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.entity.ProcessingJob;
import org.springframework.data.jpa.repository.JpaRepository;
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

    List<ProcessingJob> findByStatusOrderByUpdatedAtDesc(JobStatus status);

    List<ProcessingJob> findByMediaId(UUID mediaId);
}
