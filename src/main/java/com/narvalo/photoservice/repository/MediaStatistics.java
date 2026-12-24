package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.entity.Media;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Aggregates over media. Callers pass the access rule ({@link MediaSpecifications#visibleTo}) in the filter. */
@Repository
@RequiredArgsConstructor
public class MediaStatistics {

    private final EntityManager entityManager;

    public record MonthCount(YearMonth month, long count) { }

    public record DayCount(LocalDate day, long count) { }

    /** Items per calendar month (in {@code zone}), newest month first. */
    public List<MonthCount> countByMonth(Specification<Media> filter, ZoneId zone) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Object[]> query = cb.createQuery(Object[].class);
        Root<Media> media = query.from(Media.class);
        // Literals, not parameters: PostgreSQL must see the same expression in SELECT, GROUP BY and ORDER BY.
        Expression<String> month = cb.function("to_char", String.class,
                cb.function("timezone", java.time.LocalDateTime.class, cb.literal(zone.getId()), media.get("takenAt")),
                cb.literal("YYYY-MM"));
        query.multiselect(month, cb.count(media))
                .where(filter.toPredicate(media, query, cb))
                .groupBy(month)
                .orderBy(cb.desc(month));
        return entityManager.createQuery(query).getResultList().stream()
                .map(row -> new MonthCount(YearMonth.parse((String) row[0]), (Long) row[1]))
                .toList();
    }

    /** Items per calendar day (in {@code zone}), newest day first, at most {@code limit} days. */
    public List<DayCount> countByDay(Specification<Media> filter, ZoneId zone, int limit) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Object[]> query = cb.createQuery(Object[].class);
        Root<Media> media = query.from(Media.class);
        Expression<String> day = cb.function("to_char", String.class,
                cb.function("timezone", java.time.LocalDateTime.class, cb.literal(zone.getId()), media.get("takenAt")),
                cb.literal("YYYY-MM-DD"));
        query.multiselect(day, cb.count(media))
                .where(filter.toPredicate(media, query, cb))
                .groupBy(day)
                .orderBy(cb.desc(day));
        return entityManager.createQuery(query).setMaxResults(limit).getResultList().stream()
                .map(row -> new DayCount(LocalDate.parse((String) row[0]), (Long) row[1]))
                .toList();
    }

    /**
     * Up to {@code limit} matching items in a fixed pseudo-random order (by a hash of the id): a sample that looks
     * random but stays the same from one visit to the next, so browsers can reuse the thumbnails they have.
     */
    public List<Media> sample(Specification<Media> filter, int limit) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Media> query = cb.createQuery(Media.class);
        Root<Media> media = query.from(Media.class);
        query.select(media)
                .where(filter.toPredicate(media, query, cb))
                .orderBy(cb.asc(cb.function("md5", String.class,
                        cb.function("uuid_send", byte[].class, media.get("id")))));
        return entityManager.createQuery(query).setMaxResults(limit).getResultList();
    }

    /** The ids of all matching items, newest first, without loading the items themselves. */
    public List<UUID> ids(Specification<Media> filter) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<UUID> query = cb.createQuery(UUID.class);
        Root<Media> media = query.from(Media.class);
        query.select(media.get("id"))
                .where(filter.toPredicate(media, query, cb))
                .orderBy(cb.desc(media.get("takenAt")), cb.desc(media.get("id")));
        return entityManager.createQuery(query).getResultList();
    }

    /** The distinct camera models among the matching items, alphabetically. */
    public List<String> cameras(Specification<Media> filter) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<String> query = cb.createQuery(String.class);
        Root<Media> media = query.from(Media.class);
        Expression<String> model = media.get("cameraModel");
        query.select(model).distinct(true)
                .where(cb.and(filter.toPredicate(media, query, cb), cb.isNotNull(model)))
                .orderBy(cb.asc(model));
        return entityManager.createQuery(query).getResultList();
    }
}
