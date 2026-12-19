package com.narvalo.photoservice.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;

/**
 * Where media lives ({@code app.storage.*}). AWS S3 in production; MinIO (or any S3-compatible store) when
 * {@code endpoint} is set.
 *
 * @param bucket         the single private bucket holding originals and derivatives
 * @param region         AWS region (MinIO ignores it but the SDK needs one)
 * @param endpoint       S3 API endpoint the server uses; empty = AWS
 * @param publicEndpoint endpoint the <em>browser</em> uses in presigned URLs when it differs from {@code endpoint}
 *                       (e.g. server {@code http://minio:9000}, browser {@code http://localhost:9000}); empty = same
 * @param pathStyle      path-style URLs ({@code endpoint/bucket/key}); required by MinIO
 * @param accessKey      static credentials; empty = the AWS default chain (env, profile, instance role)
 * @param secretKey      see {@code accessKey}
 * @param presignTtl     lifetime of presigned GET/PUT URLs
 * @param createBucket   create the bucket at startup if missing (MinIO/dev only; never needed on AWS)
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(
        String bucket,
        String region,
        String endpoint,
        String publicEndpoint,
        boolean pathStyle,
        String accessKey,
        String secretKey,
        Duration presignTtl,
        boolean createBucket) {

    public StorageProperties {
        if (!StringUtils.hasText(bucket)) {
            throw new IllegalStateException("app.storage.bucket (APP_S3_BUCKET) must be set");
        }
        region = StringUtils.hasText(region) ? region : "us-east-1";
        presignTtl = presignTtl != null ? presignTtl : Duration.ofHours(1);
        if (presignTtl.compareTo(Duration.ofMinutes(15)) < 0 || presignTtl.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalStateException("app.storage.presign-ttl must be between 15 minutes and 7 days");
        }
    }

    URI endpointUri() {
        return StringUtils.hasText(endpoint) ? URI.create(endpoint) : null;
    }

    URI publicEndpointUri() {
        return StringUtils.hasText(publicEndpoint) ? URI.create(publicEndpoint) : endpointUri();
    }

    boolean hasStaticCredentials() {
        return StringUtils.hasText(accessKey) && StringUtils.hasText(secretKey);
    }
}
