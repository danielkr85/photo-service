package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.JobAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface JobAttemptRepository extends JpaRepository<JobAttempt, Long> {

    List<JobAttempt> findByJobIdOrderByAttemptDescIdDesc(Long jobId);

    /** Per media type: successful attempts finished since {@code since}, and their average duration in ms. */
    @Query(value = """
            select m.type, count(*), coalesce(avg(a.duration_ms), 0)
              from job_attempts a join processing_jobs j on j.id = a.job_id join media m on m.id = j.media_id
             where a.outcome = 'DONE' and a.finished_at >= :since
             group by m.type
            """, nativeQuery = true)
    List<Object[]> doneByType(@Param("since") Instant since);

    /** Average milliseconds per stage over successful attempts finished since {@code since}. */
    @Query(value = """
            select t.key, avg(t.value::bigint)
              from job_attempts a cross join lateral jsonb_each_text(a.timings) t
             where a.outcome = 'DONE' and a.finished_at >= :since
             group by t.key
            """, nativeQuery = true)
    List<Object[]> averageStageMillis(@Param("since") Instant since);

    @Query("select count(a) from JobAttempt a where a.outcome = com.narvalo.photoservice.entity.AttemptOutcome.DONE"
            + " and a.finishedAt >= :since")
    long countDoneSince(@Param("since") Instant since);

    @Query("select count(a) from JobAttempt a where a.outcome <> com.narvalo.photoservice.entity.AttemptOutcome.DONE"
            + " and a.finishedAt >= :since")
    long countFailedSince(@Param("since") Instant since);
}
