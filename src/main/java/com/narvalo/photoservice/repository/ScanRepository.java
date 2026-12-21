package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Scan;
import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.entity.ScanStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ScanRepository extends JpaRepository<Scan, Long> {

    @EntityGraph(attributePaths = "targetOwner")
    List<Scan> findAllByOrderByStartedAtDesc();

    @EntityGraph(attributePaths = "targetOwner")
    Optional<Scan> findWithOwnerById(Long id);

    @Query("select s.status from Scan s where s.id = :id")
    Optional<ScanStatus> findStatusById(@Param("id") Long id);

    boolean existsByTargetOwnerId(Long userId);

    /** Serializes item batches of one browser scan, so duplicates within the scan are found reliably. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Scan s where s.id = :id")
    Optional<Scan> lockById(@Param("id") Long id);

    /** Server-side scans that were running when the application stopped can't resume. */
    @Modifying
    @Query("""
            update Scan s set s.status = 'FAILED', s.error = :error, s.finishedAt = :now
             where s.status = 'RUNNING' and s.source in :sources
            """)
    int failRunning(@Param("sources") Collection<ScanSource> sources, @Param("error") String error,
            @Param("now") Instant now);
}
