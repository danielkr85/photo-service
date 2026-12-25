package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A themed album: pages of photos, videos, stickers and text. {@code pages} is the layout as JSON (a list of
 * {@code AlbumPageDto}); {@code mediaIds} are the items on those pages, kept as rows so that removing an item for good
 * also takes it out of its albums. Shared by its owner or an admin with {@code groups} and {@code users}.
 */
@Entity
@Table(name = "albums")
@Getter
@Setter
@NoArgsConstructor
public class Album {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description")
    private String description;

    /** A look the client knows, e.g. "christmas": which stickers, frames and backgrounds it offers. */
    @Column(name = "theme", nullable = false)
    private String theme;

    /** The look the site takes on while the album is open; null keeps the viewer's own. */
    @Column(name = "site_palette")
    private String sitePalette;

    /** "light" or "dark"; null keeps the viewer's own. */
    @Column(name = "site_brightness")
    private String siteBrightness;

    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "pages", nullable = false, columnDefinition = "jsonb")
    private String pages;

    @Enumerated(EnumType.STRING)
    @Column(name = "music_kind", nullable = false)
    private MusicKind musicKind;

    /** Set for {@link MusicKind#TUNE}: a tune the client can play. */
    @Column(name = "music_tune")
    private String musicTune;

    /** Goes up with every content change; a save based on an older version is refused. */
    @Column(name = "version", nullable = false)
    private int version;

    @ElementCollection
    @CollectionTable(name = "album_items", joinColumns = @JoinColumn(name = "album_id"))
    @Column(name = "media_id", nullable = false)
    private Set<UUID> mediaIds = new HashSet<>();

    /** Those of {@code mediaIds} that an admin shows to everyone here although they aren't the album owner's own. */
    @ElementCollection
    @CollectionTable(name = "album_opened_items", joinColumns = @JoinColumn(name = "album_id"))
    @Column(name = "media_id", nullable = false)
    private Set<UUID> openedIds = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "album_group_grants",
            joinColumns = @JoinColumn(name = "album_id"),
            inverseJoinColumns = @JoinColumn(name = "group_id"))
    private Set<UserGroup> groups = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "album_user_grants",
            joinColumns = @JoinColumn(name = "album_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<User> users = new HashSet<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Builder
    public Album(UUID id, User owner, String title, String description, String theme, String pages,
            Instant createdAt) {
        this.id = id;
        this.owner = owner;
        this.title = title;
        this.description = description;
        this.theme = theme;
        this.pages = pages;
        this.musicKind = MusicKind.NONE;
        this.version = 1;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Album other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return Album.class.hashCode();
    }
}
