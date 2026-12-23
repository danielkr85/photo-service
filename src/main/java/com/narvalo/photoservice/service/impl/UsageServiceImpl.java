package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.UsagePricesRequestDto;
import com.narvalo.photoservice.dto.response.UsageDto;
import com.narvalo.photoservice.repository.UsageRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.UsageService;
import com.narvalo.photoservice.storage.StorageProperties;
import com.narvalo.photoservice.usage.UsageMeter;
import com.narvalo.photoservice.usage.UsageMetric;
import com.narvalo.photoservice.usage.UsageProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UsageServiceImpl implements UsageService {

    /** AWS bills storage and transfer in GiB but calls them GB. */
    private static final double GB = 1024.0 * 1024 * 1024;
    private static final int DAYS = 30;

    private final UsageRepository repository;
    private final UsageMeter meter;
    private final UsageProperties defaults;
    private final CurrentUser currentUser;
    private final StorageProperties storageProperties;
    private final Clock clock;

    @Override
    @Transactional
    public UsageDto updatePrices(UsagePricesRequestDto r) {
        repository.savePrices(new UsageRepository.SavedPrices(r.storagePerGbMonth(), r.writePer1000(),
                r.readPer1000(), r.transferOutPerGb(), r.freeTransferGb(),
                clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS)), currentUser.id());
        log.info("Usage prices changed by user {}", currentUser.id());
        return usage();
    }

    @Override
    @Transactional
    public UsageDto resetPrices() {
        repository.deletePrices();
        log.info("Usage prices reset to the defaults by user {}", currentUser.id());
        return usage();
    }

    @Override
    public UsageDto usage() {
        UsageDto.Prices standard = new UsageDto.Prices(defaults.storagePerGbMonth(), defaults.writePer1000(),
                defaults.readPer1000(), defaults.transferOutPerGb(), defaults.freeTransferGb(), false, null);
        UsageDto.Prices prices = repository.prices()
                .map(p -> new UsageDto.Prices(p.storagePerGbMonth(), p.writePer1000(), p.readPer1000(),
                        p.transferOutPerGb(), p.freeTransferGb(), true, p.updatedAt()))
                .orElse(standard);
        meter.flush(); // include the last minute
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate thisMonth = today.withDayOfMonth(1);
        LocalDate lastMonth = thisMonth.minusMonths(1);
        LocalDate from = lastMonth.isBefore(today.minusDays(DAYS - 1)) ? lastMonth : today.minusDays(DAYS - 1);
        List<UsageRepository.DailyCount> counts = repository.daily(from);

        List<UsageDto.PeriodUsage> periods = List.of(
                period("This month", thisMonth, today, counts, prices),
                period("Last month", lastMonth, thisMonth.minusDays(1), counts, prices));

        Map<LocalDate, Map<UsageMetric, UsageRepository.DailyCount>> byDay = new TreeMap<>();
        for (LocalDate day = today.minusDays(DAYS - 1); !day.isAfter(today); day = day.plusDays(1)) {
            byDay.put(day, new EnumMap<>(UsageMetric.class));
        }
        counts.stream().filter(c -> byDay.containsKey(c.day()))
                .forEach(c -> byDay.get(c.day()).put(c.metric(), c));
        List<UsageDto.DayUsage> days = new ArrayList<>();
        byDay.forEach((day, metrics) -> days.add(new UsageDto.DayUsage(day,
                requests(metrics, UsageMetric.S3_WRITE) + requests(metrics, UsageMetric.BROWSER_UPLOAD),
                requests(metrics, UsageMetric.S3_READ), bytes(metrics, UsageMetric.S3_READ),
                bytes(metrics, UsageMetric.S3_WRITE) + bytes(metrics, UsageMetric.BROWSER_UPLOAD))));

        UsageRepository.Total originals = repository.originals();
        UsageRepository.Total derivatives = repository.derivatives();
        UsageRepository.Total trash = repository.trash();
        long totalBytes = originals.bytes() + derivatives.bytes() + trash.bytes();
        UsageDto.StorageUsage storage = new UsageDto.StorageUsage(total(originals), total(derivatives), total(trash),
                totalBytes, round(totalBytes / GB * prices.storagePerGbMonth()));

        return new UsageDto(clock.instant(), storageProperties.region(), storage, periods, days, prices, standard);
    }

    private UsageDto.PeriodUsage period(String label, LocalDate from, LocalDate to,
            List<UsageRepository.DailyCount> counts, UsageDto.Prices prices) {
        Map<UsageMetric, long[]> sums = new EnumMap<>(UsageMetric.class);
        for (UsageMetric metric : UsageMetric.values()) {
            sums.put(metric, new long[2]);
        }
        counts.stream().filter(c -> !c.day().isBefore(from) && !c.day().isAfter(to)).forEach(c -> {
            long[] sum = sums.get(c.metric());
            sum[0] += c.requests();
            sum[1] += c.bytes();
        });
        long writes = sums.get(UsageMetric.S3_WRITE)[0];
        long parts = sums.get(UsageMetric.BROWSER_UPLOAD)[0];
        long reads = sums.get(UsageMetric.S3_READ)[0];
        long downloaded = sums.get(UsageMetric.S3_READ)[1];
        double requestCost = (writes + parts) / 1000.0 * prices.writePer1000() + reads / 1000.0 * prices.readPer1000();
        double transferCost = Math.max(0, downloaded / GB - prices.freeTransferGb()) * prices.transferOutPerGb();
        return new UsageDto.PeriodUsage(label, from, to, writes, reads, sums.get(UsageMetric.S3_DELETE)[0], parts,
                downloaded, sums.get(UsageMetric.S3_WRITE)[1], sums.get(UsageMetric.BROWSER_UPLOAD)[1],
                round(requestCost), round(transferCost));
    }

    private static long requests(Map<UsageMetric, UsageRepository.DailyCount> metrics, UsageMetric metric) {
        UsageRepository.DailyCount count = metrics.get(metric);
        return count != null ? count.requests() : 0;
    }

    private static long bytes(Map<UsageMetric, UsageRepository.DailyCount> metrics, UsageMetric metric) {
        UsageRepository.DailyCount count = metrics.get(metric);
        return count != null ? count.bytes() : 0;
    }

    private static UsageDto.Total total(UsageRepository.Total total) {
        return new UsageDto.Total(total.count(), total.bytes());
    }

    private static double round(double dollars) {
        return Math.round(dollars * 100) / 100.0;
    }
}
