package com.narvalo.photoservice.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Cloud usage and cost estimates, for the admin. Counts cover what this service does with S3; files browsers load
 * straight from S3 (thumbnails, previews, videos, downloads) aren't seen by the service and aren't included.
 * Costs are estimates in USD from {@code prices}; AWS's bill is the real figure.
 */
public record UsageDto(Instant generatedAt, String region, StorageUsage storage, List<PeriodUsage> periods,
        List<DayUsage> days, Prices prices, Prices defaults) {

    public record Total(long count, long bytes) { }

    /** What the bucket holds, from the database. {@code estimatedMonthlyCost}: at the S3 Standard price. */
    public record StorageUsage(Total originals, Total derivatives, Total trash, long totalBytes,
            double estimatedMonthlyCost) { }

    /**
     * One billing month so far (UTC). {@code transferCost} applies the month's free allowance, which AWS shares
     * across the whole account.
     */
    public record PeriodUsage(String label, LocalDate from, LocalDate to, long writeRequests, long readRequests,
            long deleteRequests, long browserUploadParts, long downloadedBytes, long uploadedBytes,
            long browserUploadedBytes, double requestCost, double transferCost) { }

    /** One UTC day; {@code writeRequests} includes browser upload parts. */
    public record DayUsage(LocalDate day, long writeRequests, long readRequests, long downloadedBytes,
            long uploadedBytes) { }

    /**
     * USD. {@code custom}: an admin set these (on {@code updatedAt}); otherwise they are the configured defaults
     * ({@code app.usage.*}), which {@code defaults} always shows.
     */
    public record Prices(double storagePerGbMonth, double writePer1000, double readPer1000, double transferOutPerGb,
            double freeTransferGb, boolean custom, Instant updatedAt) { }
}
