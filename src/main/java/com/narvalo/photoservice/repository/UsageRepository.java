package com.narvalo.photoservice.repository;

import com.narvalo.photoservice.usage.UsageMetric;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

/** Read side of usage: daily S3 counts and what the bucket holds according to the database. */
@Repository
@RequiredArgsConstructor
public class UsageRepository {

    private final JdbcTemplate jdbc;

    public record DailyCount(LocalDate day, UsageMetric metric, long requests, long bytes) { }

    public record Total(long count, long bytes) { }

    /** Prices an admin set; see {@code usage_prices}. */
    public record SavedPrices(double storagePerGbMonth, double writePer1000, double readPer1000,
            double transferOutPerGb, double freeTransferGb, java.time.Instant updatedAt) { }

    public java.util.Optional<SavedPrices> prices() {
        return jdbc.query("""
                select storage_per_gb_month, write_per_1000, read_per_1000, transfer_out_per_gb, free_transfer_gb,
                       updated_at
                  from usage_prices where id = 1
                """, (rs, i) -> new SavedPrices(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4),
                rs.getDouble(5), rs.getTimestamp(6).toInstant())).stream().findFirst();
    }

    public void savePrices(SavedPrices prices, Long userId) {
        jdbc.update("""
                insert into usage_prices (id, storage_per_gb_month, write_per_1000, read_per_1000,
                                          transfer_out_per_gb, free_transfer_gb, updated_at, updated_by)
                values (1, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set storage_per_gb_month = excluded.storage_per_gb_month,
                    write_per_1000 = excluded.write_per_1000, read_per_1000 = excluded.read_per_1000,
                    transfer_out_per_gb = excluded.transfer_out_per_gb, free_transfer_gb = excluded.free_transfer_gb,
                    updated_at = excluded.updated_at, updated_by = excluded.updated_by
                """, prices.storagePerGbMonth(), prices.writePer1000(), prices.readPer1000(),
                prices.transferOutPerGb(), prices.freeTransferGb(), java.sql.Timestamp.from(prices.updatedAt()),
                userId);
    }

    public void deletePrices() {
        jdbc.update("delete from usage_prices");
    }

    public List<DailyCount> daily(LocalDate from) {
        return jdbc.query("select day, metric, requests, bytes from usage_daily where day >= ? order by day",
                (rs, i) -> new DailyCount(rs.getDate(1).toLocalDate(), UsageMetric.valueOf(rs.getString(2)),
                        rs.getLong(3), rs.getLong(4)),
                Date.valueOf(from));
    }

    /** Originals in the library (uploads still in progress left out), outside the trash. */
    public Total originals() {
        return total("select count(*), coalesce(sum(size_bytes), 0) from media"
                + " where status <> 'UPLOADING' and deleted_at is null");
    }

    public Total trash() {
        return total("select count(*), coalesce(sum(size_bytes), 0) from media where deleted_at is not null");
    }

    public Total derivatives() {
        return total("select count(*), coalesce(sum(size_bytes), 0) from media_derivatives");
    }

    private Total total(String sql) {
        return jdbc.queryForObject(sql, (rs, i) -> new Total(rs.getLong(1), rs.getLong(2)));
    }
}
