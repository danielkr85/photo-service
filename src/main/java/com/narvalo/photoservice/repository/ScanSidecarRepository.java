package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.scanning.TakeoutSidecar;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The Takeout JSON files of running scans. Plain SQL: tens of thousands of short-lived rows, written in batches. */
@Repository
@RequiredArgsConstructor
public class ScanSidecarRepository {

    private final NamedParameterJdbcTemplate jdbc;

    /** {@code folder} and {@code name} as {@code TakeoutNames} writes them. */
    public record Named(String folder, String name, TakeoutSidecar sidecar) { }

    public void add(long scanId, List<Named> sidecars) {
        jdbc.batchUpdate("""
                insert into scan_sidecars
                    (scan_id, folder, name, taken_at, latitude, longitude, description, trashed, locked)
                values (:scanId, :folder, :name, :takenAt, :latitude, :longitude, :description, :trashed, :locked)
                """, sidecars.stream().map(s -> new MapSqlParameterSource("scanId", scanId)
                .addValue("folder", s.folder())
                .addValue("name", s.name())
                .addValue("takenAt", s.sidecar().takenAt() != null ? Timestamp.from(s.sidecar().takenAt()) : null)
                .addValue("latitude", s.sidecar().latitude())
                .addValue("longitude", s.sidecar().longitude())
                .addValue("description", s.sidecar().description())
                .addValue("trashed", s.sidecar().trashed())
                .addValue("locked", s.sidecar().locked())).toArray(SqlParameterSource[]::new));
    }

    public boolean any(long scanId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from scan_sidecars where scan_id = :scanId)", Map.of("scanId", scanId),
                Boolean.class));
    }

    /** The one with the earliest of these names, in that folder. */
    public Optional<TakeoutSidecar> find(long scanId, String folder, List<String> names) {
        Map<String, TakeoutSidecar> found = new HashMap<>();
        jdbc.query("""
                select name, taken_at, latitude, longitude, description, trashed, locked from scan_sidecars
                 where scan_id = :scanId and folder = :folder and name in (:names)
                """, Map.of("scanId", scanId, "folder", folder, "names", names), row -> {
            Timestamp takenAt = row.getTimestamp("taken_at");
            found.put(row.getString("name"), new TakeoutSidecar(takenAt != null ? takenAt.toInstant() : null,
                    row.getObject("latitude", Double.class), row.getObject("longitude", Double.class),
                    row.getString("description"), row.getBoolean("trashed"), row.getBoolean("locked")));
        });
        return names.stream().map(found::get).filter(java.util.Objects::nonNull).findFirst();
    }

    public void deleteAll(long scanId) {
        jdbc.update("delete from scan_sidecars where scan_id = :scanId", Map.of("scanId", scanId));
    }
}
