package com.narvalo.photoservice.usage;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counts S3 requests and bytes in memory (cheap enough to call on every request) and adds them to
 * {@code usage_daily} once a minute and at shutdown. Days are UTC, like AWS billing. A failed write keeps the counts
 * for the next try.
 */
@Slf4j
@Component
public class UsageMeter {

    private record Counter(LongAdder requests, LongAdder bytes) { }

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<UsageMetric, Counter> counters = new EnumMap<>(UsageMetric.class);

    public UsageMeter(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        for (UsageMetric metric : UsageMetric.values()) {
            counters.put(metric, new Counter(new LongAdder(), new LongAdder()));
        }
    }

    public void record(UsageMetric metric, long requests, long bytes) {
        Counter counter = counters.get(metric);
        counter.requests().add(requests);
        counter.bytes().add(Math.max(0, bytes));
    }

    /** Writes what was counted since the last flush, in its own transaction (callers may be read-only). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Scheduled(fixedDelayString = "${app.usage.flush-interval:PT1M}")
    public synchronized void flush() {
        LocalDate day = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        counters.forEach((metric, counter) -> {
            long requests = counter.requests().sumThenReset();
            long bytes = counter.bytes().sumThenReset();
            if (requests == 0 && bytes == 0) {
                return;
            }
            try {
                jdbc.update("""
                        insert into usage_daily (day, metric, requests, bytes) values (?, ?, ?, ?)
                        on conflict (day, metric)
                        do update set requests = usage_daily.requests + excluded.requests,
                                      bytes = usage_daily.bytes + excluded.bytes
                        """, Date.valueOf(day), metric.name(), requests, bytes);
            } catch (RuntimeException e) {
                counter.requests().add(requests);
                counter.bytes().add(bytes);
                log.warn("Could not save usage counts, will try again: {}", e.getMessage());
            }
        });
    }

    @PreDestroy
    void shutdown() {
        flush();
    }
}
