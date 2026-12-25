package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for accessing User entities. Emails are stored lower-cased, so callers normalize before querying.
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleSubject(String googleSubject);

    Optional<User> findByLinkTokenHash(String linkTokenHash);

    boolean existsByEmail(String email);

    boolean existsByRole(UserRole role);
}
