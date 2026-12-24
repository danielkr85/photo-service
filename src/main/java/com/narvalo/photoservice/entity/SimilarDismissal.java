package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A "similar photos" suggestion an admin discarded. Photos in the same dismissal no longer count as alike, but each
 * can still be suggested together with others (a copy added later, for example).
 */
@Entity
@Table(name = "similar_dismissals")
@Getter
@Setter
@NoArgsConstructor
public class SimilarDismissal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ElementCollection
    @CollectionTable(name = "similar_dismissal_items", joinColumns = @JoinColumn(name = "dismissal_id"))
    @Column(name = "media_id", nullable = false)
    private Set<UUID> mediaIds = new HashSet<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Builder
    public SimilarDismissal(Set<UUID> mediaIds, Instant createdAt) {
        this.mediaIds = mediaIds != null ? new HashSet<>(mediaIds) : new HashSet<>();
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof SimilarDismissal other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return SimilarDismissal.class.hashCode();
    }
}
