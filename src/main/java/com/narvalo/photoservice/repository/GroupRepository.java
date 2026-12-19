package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.UserGroup;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GroupRepository extends JpaRepository<UserGroup, Long> {

    @EntityGraph(attributePaths = "members")
    List<UserGroup> findAllByOrderByNameAsc();

    @EntityGraph(attributePaths = "members")
    Optional<UserGroup> findWithMembersById(Long id);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    /** Groups the user belongs to, by name. */
    @Query("select g from UserGroup g join g.members m where m.id = :userId order by g.name")
    List<UserGroup> findAllByMemberId(@Param("userId") Long userId);

    @Modifying
    @Query(value = "delete from user_group_members where user_id = :userId", nativeQuery = true)
    void deleteMembershipsOfUser(@Param("userId") Long userId);
}
