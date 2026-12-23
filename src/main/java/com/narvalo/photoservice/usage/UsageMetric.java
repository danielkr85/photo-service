package com.narvalo.photoservice.usage;

/**
 * What {@link UsageMeter} counts, per UTC day. Requests are billed by kind; bytes matter for data transfer.
 * <ul>
 * <li>{@code S3_WRITE}: PUT, COPY, POST and LIST requests the service makes; bytes: what it uploads (free).
 * <li>{@code S3_READ}: GET, HEAD and other read requests; bytes: what it downloads (data transfer out of AWS, billed
 * past the free allowance).
 * <li>{@code S3_DELETE}: deletes and aborted uploads (free).
 * <li>{@code BROWSER_UPLOAD}: parts browsers PUT to presigned URLs (write requests); bytes: the files (free).
 * </ul>
 */
public enum UsageMetric {
    S3_WRITE, S3_READ, S3_DELETE, BROWSER_UPLOAD
}
