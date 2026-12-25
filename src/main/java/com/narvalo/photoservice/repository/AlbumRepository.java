package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Album;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Albums. An album is visible to its owner, to admins, and to the users and members of the groups it is shared with:
 * user-facing code must use the {@code visible} finders.
 */
@Repository
public interface AlbumRepository extends JpaRepository<Album, UUID> {

    String VISIBLE = """
            (:admin = true or a.owner.id = :userId
              or exists (select 1 from Album b join b.users u where b.id = a.id and u.id = :userId)
              or exists (select 1 from Album c join c.groups g join g.members m where c.id = a.id and m.id = :userId))
            """;

    @EntityGraph(attributePaths = "owner")
    @Query("select a from Album a where " + VISIBLE + " order by a.updatedAt desc, a.id")
    List<Album> findVisible(@Param("userId") long userId, @Param("admin") boolean admin);

    @EntityGraph(attributePaths = "owner")
    @Query("select a from Album a where a.id = :id and " + VISIBLE)
    Optional<Album> findVisibleById(@Param("id") UUID id, @Param("userId") long userId,
            @Param("admin") boolean admin);

    /** For changes: two saves at the same moment run one after the other, so the version check can't miss one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Album a where a.id = :id")
    Optional<Album> lockById(@Param("id") UUID id);

    boolean existsByOwnerId(Long ownerId);
}
