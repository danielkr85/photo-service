package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Tag;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TagRepository extends JpaRepository<Tag, Long> {

    @EntityGraph(attributePaths = "groups")
    List<Tag> findAllByOrderByNameAsc();

    @EntityGraph(attributePaths = "groups")
    Optional<Tag> findWithGroupsById(Long id);

    Optional<Tag> findByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

}
