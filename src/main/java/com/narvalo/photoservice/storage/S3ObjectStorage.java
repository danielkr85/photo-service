package com.narvalo.photoservice.storage;

import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link ObjectStorage} on the AWS SDK v2. Works against AWS S3 and MinIO alike (see {@link StorageProperties}).
 * <p>
 * Presigned GET URLs are cached and reused until they have less than a quarter of their lifetime left: a fresh
 * signature on every listing would change the URL each time and defeat the browser cache for thumbnails.
 */
@Slf4j
public class S3ObjectStorage implements ObjectStorage {

    private static final int MAX_CACHED_URLS = 50_000;

    private final S3Client client;
    private final S3Presigner presigner;
    private final String bucket;
    private final Duration ttl;
    private final Clock clock;
    private final Map<String, PresignedUrl> getUrlCache = new ConcurrentHashMap<>();

    public S3ObjectStorage(S3Client client, S3Presigner presigner, StorageProperties properties, Clock clock) {
        this.client = client;
        this.presigner = presigner;
        this.bucket = properties.bucket();
        this.ttl = properties.presignTtl();
        this.clock = clock;
    }

    @Override
    public String createMultipartUpload(String key, String contentType) {
        return client.createMultipartUpload(b -> b.bucket(bucket).key(key).contentType(contentType)).uploadId();
    }

    @Override
    public String presignUploadPart(String key, String uploadId, int partNumber) {
        return presigner.presignUploadPart(p -> p.signatureDuration(ttl)
                        .uploadPartRequest(r -> r.bucket(bucket).key(key).uploadId(uploadId).partNumber(partNumber)))
                .url().toString();
    }

    @Override
    public void completeMultipartUpload(String key, String uploadId, List<CompletedPart> parts) {
        CompletedMultipartUpload upload = CompletedMultipartUpload.builder()
                .parts(parts.stream()
                        .sorted(Comparator.comparingInt(CompletedPart::partNumber))
                        .map(p -> software.amazon.awssdk.services.s3.model.CompletedPart.builder()
                                .partNumber(p.partNumber()).eTag(p.etag()).build())
                        .toList())
                .build();
        try {
            client.completeMultipartUpload(b -> b.bucket(bucket).key(key).uploadId(uploadId).multipartUpload(upload));
        } catch (S3Exception e) {
            if (e.statusCode() == 400 || e.statusCode() == 404) {
                // InvalidPart (wrong ETag or a part never sent), InvalidPartOrder, EntityTooSmall, NoSuchUpload:
                // the client's mistake; the upload stays open so it can retry with the right parts.
                throw new IllegalArgumentException("The upload could not be completed ("
                        + e.awsErrorDetails().errorCode() + "): check that every part was sent and its ETag");
            }
            throw e;
        }
    }

    @Override
    public void abortMultipartUpload(String key, String uploadId) {
        try {
            client.abortMultipartUpload(b -> b.bucket(bucket).key(key).uploadId(uploadId));
        } catch (S3Exception e) {
            // Already completed or aborted (or expired by the lifecycle rule): nothing left to clean up.
            log.debug("Abort of multipart upload for {} ignored: {}", key, e.awsErrorDetails().errorCode());
        }
    }

    @Override
    public long size(String key) {
        try {
            return client.headObject(b -> b.bucket(bucket).key(key)).contentLength();
        } catch (NoSuchKeyException e) {
            return -1;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return -1;
            }
            throw e;
        }
    }

    @Override
    public void download(String key, Path target) {
        try {
            Files.createDirectories(target.getParent());
            Path partial = target.resolveSibling(target.getFileName() + ".partial");
            client.getObject(b -> b.bucket(bucket).key(key), ResponseTransformer.toFile(partial));
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not write " + target, e);
        }
    }

    @Override
    public void upload(String key, Path source, String contentType) {
        client.putObject(b -> b.bucket(bucket).key(key).contentType(contentType)
                        // Derivatives never change once written: let browsers keep them.
                        .cacheControl("private, max-age=31536000, immutable"),
                RequestBody.fromFile(source));
    }

    @Override
    public void delete(String key) {
        client.deleteObject(b -> b.bucket(bucket).key(key));
        getUrlCache.keySet().removeIf(cacheKey -> cacheKey.startsWith(key + "|"));
    }

    @Override
    public PresignedUrl presignGet(String key, String downloadFilename) {
        Instant now = clock.instant();
        String cacheKey = key + "|" + (downloadFilename == null ? "" : downloadFilename);
        PresignedUrl cached = getUrlCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now.plus(ttl.dividedBy(4)))) {
            return cached;
        }
        if (getUrlCache.size() > MAX_CACHED_URLS) {
            getUrlCache.values().removeIf(url -> !url.expiresAt().isAfter(now));
            if (getUrlCache.size() > MAX_CACHED_URLS) {
                getUrlCache.clear();
            }
        }
        String url = presigner.presignGetObject(p -> p.signatureDuration(ttl).getObjectRequest(r -> {
            r.bucket(bucket).key(key);
            if (downloadFilename != null) {
                r.responseContentDisposition(contentDisposition(downloadFilename));
            }
        })).url().toString();
        PresignedUrl presigned = new PresignedUrl(url, now.plus(ttl));
        getUrlCache.put(cacheKey, presigned);
        return presigned;
    }

    @Override
    public Instant uploadUrlsExpireAt() {
        return clock.instant().plus(ttl);
    }

    /** RFC 6266: an ASCII fallback plus the exact UTF-8 name. */
    static String contentDisposition(String filename) {
        String ascii = filename.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "_").replace("\\", "_");
        String encoded = java.net.URLEncoder.encode(filename, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }
}
