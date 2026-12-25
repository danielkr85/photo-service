package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * A person who can sign in. {@code email} is stored lower-cased and is unique; null for people who only use a personal
 * link.
 * <p>
 * {@code passwordHash} (BCrypt) is null for users who can only sign in with Google; {@code googleSubject} is the
 * stable Google account id, set once the user signs in with Google.
 */
@Entity
@Table(name = "users")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", unique = true)
    private String email;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "password_hash")
    private String passwordHash;

    /** BCrypt hash of the PIN that unlocks sensitive items; null until the user chooses one. */
    @Column(name = "pin_hash")
    private String pinHash;

    /** The site's look, null until the user chooses one: a palette the client knows, and "light", "dark" or "auto". */
    @Column(name = "theme_palette")
    private String themePalette;

    @Column(name = "theme_brightness")
    private String themeBrightness;

    @Column(name = "google_subject", unique = true)
    private String googleSubject;

    /** SHA-256 hash of the secret in the user's personal sign-in link; null without one. Only for ALBUM_VIEWER. */
    @Column(name = "link_token_hash", unique = true)
    private String linkTokenHash;

    /** Set together with {@code linkTokenHash}; sessions started with the link end then too. */
    @Column(name = "link_expires_at")
    private Instant linkExpiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private UserRole role;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder
    public User(Long id, String email, String displayName, String passwordHash, String googleSubject,
            UserRole role, boolean enabled, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.googleSubject = googleSubject;
        this.role = role;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof User other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return User.class.hashCode();
    }
}
