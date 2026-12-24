package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.Tag;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.UUID;

/**
 * Query building blocks for media. {@link #visibleTo} is <strong>the</strong> access rule: every user-facing media
 * query must include it.
 */
public final class MediaSpecifications {

    private MediaSpecifications() {}

    /**
     * Tag-based access control:
     * <ul>
     *   <li>owners see all their own items, unfinished uploads included;</li>
     *   <li>admins also see everyone else's items once uploaded (processing, ready or failed);</li>
     *   <li>everyone else sees READY items carrying at least one tag granted to a group they belong to, unless the
     *       item is in the trash.</li>
     * </ul>
     */
    public static Specification<Media> visibleTo(long userId, boolean admin) {
        return (root, query, cb) -> {
            Predicate mine = cb.equal(root.get("owner").get("id"), userId);
            if (admin) {
                return cb.or(mine, cb.notEqual(root.get("status"), MediaStatus.UPLOADING));
            }
            Subquery<Integer> granted = query.subquery(Integer.class);
            Root<Media> m = granted.from(Media.class);
            Join<Media, Tag> tag = m.join("tags");
            Join<Tag, UserGroup> group = tag.join("groups");
            Join<UserGroup, User> member = group.join("members");
            granted.select(cb.literal(1))
                    .where(cb.equal(m.get("id"), root.get("id")), cb.equal(member.get("id"), userId));
            return cb.or(mine, cb.and(cb.equal(root.get("status"), MediaStatus.READY),
                    cb.isNull(root.get("deletedAt")), cb.exists(granted)));
        };
    }

    public static Specification<Media> hasId(UUID id) {
        return (root, query, cb) -> cb.equal(root.get("id"), id);
    }

    /** The library never lists unfinished uploads, not even to their owner. */
    public static Specification<Media> uploaded() {
        return (root, query, cb) -> cb.notEqual(root.get("status"), MediaStatus.UPLOADING);
    }

    /** Either only the trash or only the library proper; the two are never listed together. */
    public static Specification<Media> inTrash(boolean trashed) {
        return (root, query, cb) -> trashed ? cb.isNotNull(root.get("deletedAt")) : cb.isNull(root.get("deletedAt"));
    }

    public static Specification<Media> takenWith(String cameraModel) {
        return (root, query, cb) -> cb.equal(root.get("cameraModel"), cameraModel);
    }

    public static Specification<Media> hasLocation() {
        return (root, query, cb) -> cb.isNotNull(root.get("latitude"));
    }

    public static Specification<Media> sensitive(boolean sensitive) {
        return (root, query, cb) -> cb.equal(root.get("sensitive"), sensitive);
    }

    public static Specification<Media> ownedBy(long userId) {
        return (root, query, cb) -> cb.equal(root.get("owner").get("id"), userId);
    }

    public static Specification<Media> notOwnedBy(long userId) {
        return (root, query, cb) -> cb.notEqual(root.get("owner").get("id"), userId);
    }

    public static Specification<Media> ofType(MediaType type) {
        return (root, query, cb) -> cb.equal(root.get("type"), type);
    }

    public static Specification<Media> takenFrom(Instant from) {
        return (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("takenAt"), from);
    }

    public static Specification<Media> takenBefore(Instant before) {
        return (root, query, cb) -> cb.lessThan(root.get("takenAt"), before);
    }

    /** Carries at least one of the tags. */
    public static Specification<Media> hasAnyTag(Collection<Long> tagIds) {
        return (root, query, cb) -> {
            Subquery<Integer> sub = query.subquery(Integer.class);
            Root<Media> m = sub.from(Media.class);
            Join<Media, Tag> tag = m.join("tags");
            sub.select(cb.literal(1)).where(cb.equal(m.get("id"), root.get("id")), tag.get("id").in(tagIds));
            return cb.exists(sub);
        };
    }

    /** Carries every one of the tags. */
    public static Specification<Media> hasAllTags(Collection<Long> tagIds) {
        return tagIds.stream()
                .map(id -> hasAnyTag(java.util.List.of(id)))
                .reduce(Specification.unrestricted(), Specification::and);
    }

    /** Case-insensitive substring match on title, description or file name (trigram-indexed). */
    public static Specification<Media> matches(String text) {
        String pattern = "%" + escapeLike(text.strip().toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(root.get("description")), pattern, '\\'),
                cb.like(cb.lower(root.get("originalFilename")), pattern, '\\'));
    }

    /** Carries no tags at all, so only its owner (and admins) can see it. */
    public static Specification<Media> untagged() {
        return (root, query, cb) -> cb.isEmpty(root.get("tags"));
    }

    /** Keyset paging, newest first: items strictly after the cursor in (takenAt desc, id desc) order. */
    public static Specification<Media> after(Instant takenAt, UUID id) {
        return (root, query, cb) -> cb.or(
                cb.lessThan(root.get("takenAt"), takenAt),
                cb.and(cb.equal(root.get("takenAt"), takenAt), cb.lessThan(root.get("id"), id)));
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
