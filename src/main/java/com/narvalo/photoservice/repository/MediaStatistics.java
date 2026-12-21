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

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

/** Aggregates over media. Callers pass the access rule ({@link MediaSpecifications#visibleTo}) in the filter. */
@Repository
@RequiredArgsConstructor
public class MediaStatistics {

    private final EntityManager entityManager;

    public record MonthCount(YearMonth month, long count) { }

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
