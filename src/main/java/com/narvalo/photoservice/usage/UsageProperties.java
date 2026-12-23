package com.narvalo.photoservice.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Usage counting and the prices cost estimates use ({@code app.usage.*}). Defaults are AWS's list prices for S3
 * Standard in us-east-1/us-east-2 (USD); check them against the AWS pricing page for other regions.
 *
 * @param flushInterval     how often counts are written to the database
 * @param storagePerGbMonth S3 Standard storage, per GB-month (Intelligent-Tiering and IA cost less)
 * @param writePer1000      PUT, COPY, POST and LIST requests, per 1,000
 * @param readPer1000       GET, HEAD and other reads, per 1,000
 * @param transferOutPerGb  data transfer out to the internet, per GB
 * @param freeTransferGb    free data transfer out per month (account-wide, shared with every AWS service)
 */
@ConfigurationProperties(prefix = "app.usage")
public record UsageProperties(
        Duration flushInterval,
        Double storagePerGbMonth,
        Double writePer1000,
        Double readPer1000,
        Double transferOutPerGb,
        Double freeTransferGb) {

    public UsageProperties {
        flushInterval = flushInterval != null ? flushInterval : Duration.ofMinutes(1);
        storagePerGbMonth = storagePerGbMonth != null ? storagePerGbMonth : 0.023;
        writePer1000 = writePer1000 != null ? writePer1000 : 0.005;
        readPer1000 = readPer1000 != null ? readPer1000 : 0.0004;
        transferOutPerGb = transferOutPerGb != null ? transferOutPerGb : 0.09;
        freeTransferGb = freeTransferGb != null ? freeTransferGb : 100.0;
    }
}
