package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A refresh token handed to a client in an HttpOnly cookie. Only the SHA-256 hash of the token is stored.
 * <p>
 * Tokens are single use: each refresh revokes the presented token and issues a new one in the same
 * {@code familyId}. Presenting an already-revoked token means it was stolen or replayed, so the whole family
 * (every session descended from that login) is revoked.
 */
@Entity
@Table(name = "refresh_tokens")
@Getter
@Setter
@NoArgsConstructor
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "family_id", nullable = false, length = 36)
    private String familyId;

    /** The {@link User#getLinkTokenHash() link} this login used; null for other logins. Over once the link changes. */
    @Column(name = "link_token_hash", length = 64)
    private String linkTokenHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Builder
    public RefreshToken(Long id, User user, String tokenHash, String familyId, String linkTokenHash, Instant createdAt,
            Instant expiresAt, Instant revokedAt) {
        this.id = id;
        this.user = user;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.linkTokenHash = linkTokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.revokedAt = revokedAt;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof RefreshToken other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return RefreshToken.class.hashCode();
    }
}
