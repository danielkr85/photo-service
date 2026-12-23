package com.narvalo.photoservice.storage;

import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * {@link ObjectStorage} on the AWS SDK v2. Works against AWS S3 and MinIO alike (see {@link StorageProperties}).
 * <p>
 * Presigned GET URLs are cached and reused until they have less than a quarter of their lifetime left: a fresh
 * signature on every listing would change the URL each time and defeat the browser cache for thumbnails.
 */
@Slf4j
public class S3ObjectStorage implements ObjectStorage {

    private static final int MAX_CACHED_URLS = 50_000;
    static final long RANGE_BYTES = 8L * 1024 * 1024;
    static final int PARALLEL_RANGES = 8;
    private static final String DERIVATIVES = "derivatives/";
    /** Originals and derivatives never change once written: let browsers keep them. */
    private static final String IMMUTABLE = "private, max-age=31536000, immutable";
    private static final long MULTIPART_THRESHOLD = 100L * 1024 * 1024;
    private static final long PART_SIZE = 64L * 1024 * 1024;
    /** S3's limit for a single CopyObject. */
    private static final long MAX_SINGLE_COPY = 5L * 1024 * 1024 * 1024;
    private static final long COPY_PART_SIZE = 512L * 1024 * 1024;

    private final S3Client client;
    private final S3Presigner presigner;
    private final String bucket;
    private final Duration ttl;
    private final Duration derivativeTtl;
    private final Clock clock;
    private final Map<String, PresignedUrl> getUrlCache = new ConcurrentHashMap<>();

    public S3ObjectStorage(S3Client client, S3Presigner presigner, StorageProperties properties, Clock clock) {
        this.client = client;
        this.presigner = presigner;
        this.bucket = properties.bucket();
        this.ttl = properties.presignTtl();
        this.derivativeTtl = properties.derivativePresignTtl();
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

    /**
     * Large objects come down as {@value #RANGE_BYTES}-byte ranges, {@value #PARALLEL_RANGES} at a time: one
     * connection to S3 can be several times slower than the line (measured on the server: 0.9 MB/s for one
     * connection, 4 MB/s for eight). Every range is pinned to the object's ETag, so a file replaced mid-download
     * fails instead of mixing two versions.
     */
    @Override
    public void download(String key, Path target) {
        try {
            Files.createDirectories(target.getParent());
            Path partial = target.resolveSibling(target.getFileName() + ".partial");
            HeadObjectResponse head = client.headObject(b -> b.bucket(bucket).key(key));
            if (head.contentLength() <= 2 * RANGE_BYTES) {
                client.getObject(b -> b.bucket(bucket).key(key).ifMatch(head.eTag()),
                        ResponseTransformer.toFile(partial));
            } else {
                downloadRanges(key, head.eTag(), head.contentLength(), partial);
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not write " + target, e);
        }
    }

    private void downloadRanges(String key, String eTag, long size, Path partial) throws java.io.IOException {
        Files.deleteIfExists(partial);
        Semaphore permits = new Semaphore(PARALLEL_RANGES);
        try (FileChannel file = FileChannel.open(partial, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> ranges = new ArrayList<>();
            for (long start = 0; start < size; start += RANGE_BYTES) {
                long first = start;
                long last = Math.min(start + RANGE_BYTES, size) - 1;
                ranges.add(executor.submit(() -> {
                    permits.acquire();
                    try {
                        downloadRange(key, eTag, first, last, file);
                    } finally {
                        permits.release();
                    }
                    return null;
                }));
            }
            try {
                for (Future<?> range : ranges) {
                    range.get();
                }
            } catch (ExecutionException e) {
                executor.shutdownNow();
                if (e.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new java.io.IOException("Downloading " + key + " failed", e.getCause());
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
                throw new java.io.InterruptedIOException("Interrupted while downloading " + key);
            }
        }
    }

    private void downloadRange(String key, String eTag, long first, long last, FileChannel file)
            throws java.io.IOException {
        try (ResponseInputStream<GetObjectResponse> in = client.getObject(b -> b.bucket(bucket).key(key)
                .ifMatch(eTag).range("bytes=" + first + "-" + last))) {
            byte[] buffer = new byte[64 * 1024];
            long position = first;
            int read;
            while ((read = in.read(buffer)) > 0) {
                ByteBuffer chunk = ByteBuffer.wrap(buffer, 0, read);
                while (chunk.hasRemaining()) {
                    position += file.write(chunk, position);
                }
            }
            if (position != last + 1) {
                throw new java.io.IOException("S3 sent " + (position - first) + " bytes of " + key + " range "
                        + first + "-" + last);
            }
        }
    }

    @Override
    public void upload(String key, Path source, String contentType) {
        long size;
        try {
            size = Files.size(source);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not read " + source, e);
        }
        if (size <= MULTIPART_THRESHOLD) {
            client.putObject(b -> b.bucket(bucket).key(key).contentType(contentType).cacheControl(IMMUTABLE),
                    RequestBody.fromFile(source));
            return;
        }
        String uploadId = client.createMultipartUpload(b -> b.bucket(bucket).key(key).contentType(contentType)
                .cacheControl(IMMUTABLE)).uploadId();
        try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(source)) {
            List<CompletedPart> parts = new java.util.ArrayList<>();
            int number = 1;
            for (long offset = 0; offset < size; offset += PART_SIZE, number++) {
                long length = Math.min(PART_SIZE, size - offset);
                java.io.InputStream in = java.nio.channels.Channels.newInputStream(channel.position(offset));
                int partNumber = number;
                String etag = client.uploadPart(b -> b.bucket(bucket).key(key).uploadId(uploadId)
                                .partNumber(partNumber).contentLength(length),
                        RequestBody.fromInputStream(new BoundedInputStream(in, length), length)).eTag();
                parts.add(new CompletedPart(partNumber, etag));
            }
            completeMultipartUpload(key, uploadId, parts);
        } catch (java.io.IOException | RuntimeException e) {
            abortMultipartUpload(key, uploadId);
            throw e instanceof RuntimeException r ? r : new IllegalStateException("Upload of " + source + " failed", e);
        }
    }

    @Override
    public void copyFrom(String sourceBucket, String sourceKey, String key, String contentType) {
        long size = client.headObject(b -> b.bucket(sourceBucket).key(sourceKey)).contentLength();
        if (size <= MAX_SINGLE_COPY) {
            client.copyObject(b -> b.sourceBucket(sourceBucket).sourceKey(sourceKey)
                    .destinationBucket(bucket).destinationKey(key)
                    .metadataDirective(software.amazon.awssdk.services.s3.model.MetadataDirective.REPLACE)
                    // Leave the source's tags behind: copying them needs s3:PutObjectTagging, which the service
                    // doesn't have, and the scan has already read the date they hold.
                    .taggingDirective(software.amazon.awssdk.services.s3.model.TaggingDirective.REPLACE)
                    .contentType(contentType).cacheControl(IMMUTABLE));
            return;
        }
        String uploadId = client.createMultipartUpload(b -> b.bucket(bucket).key(key).contentType(contentType)
                .cacheControl(IMMUTABLE)).uploadId();
        try {
            List<CompletedPart> parts = new java.util.ArrayList<>();
            int number = 1;
            for (long offset = 0; offset < size; offset += COPY_PART_SIZE, number++) {
                String range = "bytes=" + offset + "-" + (Math.min(size, offset + COPY_PART_SIZE) - 1);
                int partNumber = number;
                String etag = client.uploadPartCopy(b -> b.sourceBucket(sourceBucket).sourceKey(sourceKey)
                        .destinationBucket(bucket).destinationKey(key).uploadId(uploadId)
                        .partNumber(partNumber).copySourceRange(range)).copyPartResult().eTag();
                parts.add(new CompletedPart(partNumber, etag));
            }
            completeMultipartUpload(key, uploadId, parts);
        } catch (RuntimeException e) {
            abortMultipartUpload(key, uploadId);
            throw e;
        }
    }

    @Override
    public void list(String sourceBucket, String prefix, java.util.function.Consumer<StoredObject> consumer) {
        client.listObjectsV2Paginator(b -> b.bucket(sourceBucket).prefix(prefix == null ? "" : prefix))
                .contents()
                .forEach(o -> consumer.accept(new StoredObject(o.key(), o.size(), o.lastModified())));
    }

    @Override
    public java.io.InputStream open(String sourceBucket, String key, long size) throws java.io.IOException {
        if (size <= 2 * RANGE_BYTES) {
            return client.getObject(b -> b.bucket(sourceBucket).key(key));
        }
        return new RangedObjectStream(client, sourceBucket, key, size, RANGE_BYTES, PARALLEL_RANGES);
    }

    @Override
    public Map<String, String> tags(String sourceBucket, String key) {
        try {
            return client.getObjectTagging(b -> b.bucket(sourceBucket).key(key)).tagSet().stream()
                    .collect(java.util.stream.Collectors.toMap(
                            software.amazon.awssdk.services.s3.model.Tag::key,
                            software.amazon.awssdk.services.s3.model.Tag::value, (a, b) -> a));
        } catch (S3Exception e) {
            if (e.statusCode() == 403) {
                throw new NotAllowedException("Not allowed to read the tags of objects in " + sourceBucket);
            }
            throw e;
        }
    }

    @Override
    public String bucket() {
        return bucket;
    }

    @Override
    public void delete(String key) {
        client.deleteObject(b -> b.bucket(bucket).key(key));
        getUrlCache.keySet().removeIf(cacheKey -> cacheKey.startsWith(key + "|"));
    }

    @Override
    public PresignedUrl presignGet(String key, String downloadFilename) {
        Instant now = clock.instant();
        // Derivatives never change and are what grids load by the hundred: long-lived URLs keep browsers' caches
        // warm. Originals (full resolution, downloads) keep the short lifetime.
        Duration lifetime = key.startsWith(DERIVATIVES) && downloadFilename == null ? derivativeTtl : ttl;
        String cacheKey = key + "|" + (downloadFilename == null ? "" : downloadFilename);
        PresignedUrl cached = getUrlCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now.plus(lifetime.dividedBy(4)))) {
            return cached;
        }
        if (getUrlCache.size() > MAX_CACHED_URLS) {
            getUrlCache.values().removeIf(url -> !url.expiresAt().isAfter(now));
            if (getUrlCache.size() > MAX_CACHED_URLS) {
                getUrlCache.clear();
            }
        }
        String url = presigner.presignGetObject(p -> p.signatureDuration(lifetime).getObjectRequest(r -> {
            r.bucket(bucket).key(key);
            if (downloadFilename != null) {
                r.responseContentDisposition(contentDisposition(downloadFilename));
            }
        })).url().toString();
        PresignedUrl presigned = new PresignedUrl(url, now.plus(lifetime));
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

    /** Reads at most {@code limit} bytes without closing the underlying channel stream. */
    private static final class BoundedInputStream extends java.io.InputStream {
        private final java.io.InputStream in;
        private long remaining;

        BoundedInputStream(java.io.InputStream in, long limit) {
            this.in = in;
            this.remaining = limit;
        }

        @Override
        public int read() throws java.io.IOException {
            if (remaining <= 0) {
                return -1;
            }
            int b = in.read();
            if (b >= 0) {
                remaining--;
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int off, int len) throws java.io.IOException {
            if (remaining <= 0) {
                return -1;
            }
            int n = in.read(buffer, off, (int) Math.min(len, remaining));
            if (n > 0) {
                remaining -= n;
            }
            return n;
        }
    }
}
