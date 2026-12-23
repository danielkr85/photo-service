package com.narvalo.photoservice.storage;

import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Reads an S3 object front to back while fetching up to {@code parallel} ranges of it at once, so a reader that
 * needs the bytes in order (a hash) isn't held to one connection's speed. The first range is fetched up front and
 * its ETag pins the others: if the object changes during the read, the read fails instead of mixing versions.
 * Holds at most {@code parallel} ranges in memory.
 */
final class RangedObjectStream extends InputStream {

    private final S3Client client;
    private final String bucket;
    private final String key;
    private final long size;
    private final long rangeBytes;
    private final int parallel;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Deque<Future<byte[]>> pending = new ArrayDeque<>();
    private final String eTag;
    private long nextStart;
    private byte[] current;
    private int position;

    RangedObjectStream(S3Client client, String bucket, String key, long size, long rangeBytes, int parallel)
            throws IOException {
        this.client = client;
        this.bucket = bucket;
        this.key = key;
        this.size = size;
        this.rangeBytes = rangeBytes;
        this.parallel = parallel;
        try {
            ResponseBytes<GetObjectResponse> first = client.getObjectAsBytes(b -> b.bucket(bucket).key(key)
                    .range(range(0)));
            this.eTag = first.response().eTag();
            this.current = checked(first.asByteArray(), 0);
        } catch (RuntimeException e) {
            executor.close();
            throw e;
        }
        this.nextStart = current.length;
        fill();
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        while (current == null || position == current.length) {
            if (pending.isEmpty()) {
                return -1;
            }
            current = next();
            position = 0;
            fill();
        }
        int n = Math.min(length, current.length - position);
        System.arraycopy(current, position, buffer, offset, n);
        position += n;
        return n;
    }

    @Override
    public void close() {
        pending.forEach(f -> f.cancel(true));
        pending.clear();
        executor.shutdownNow();
    }

    private void fill() {
        while (pending.size() < parallel - 1 && nextStart < size) {
            long start = nextStart;
            nextStart = Math.min(size, start + rangeBytes);
            pending.add(executor.submit(() -> checked(client.getObjectAsBytes(b -> b.bucket(bucket).key(key)
                    .ifMatch(eTag).range(range(start))).asByteArray(), start)));
        }
    }

    private byte[] next() throws IOException {
        try {
            return pending.poll().get();
        } catch (ExecutionException e) {
            close();
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IOException("Reading " + key + " failed", e.getCause());
        } catch (InterruptedException e) {
            close();
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while reading " + key);
        }
    }

    private String range(long start) {
        return "bytes=" + start + "-" + (Math.min(size, start + rangeBytes) - 1);
    }

    private byte[] checked(byte[] bytes, long start) throws IOException {
        long expected = Math.min(size, start + rangeBytes) - start;
        if (bytes.length != expected) {
            throw new IOException("S3 sent " + bytes.length + " bytes of " + key + " at " + start + ", expected "
                    + expected + " (did the object change since it was listed?)");
        }
        return bytes;
    }
}
