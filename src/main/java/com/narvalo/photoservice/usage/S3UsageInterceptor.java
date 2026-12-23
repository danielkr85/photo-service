package com.narvalo.photoservice.usage;

import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.core.interceptor.SdkExecutionAttribute;
import software.amazon.awssdk.http.SdkHttpHeaders;

import java.util.Set;

/**
 * Counts every request the service's S3 client makes, by billing class, and the bytes it moves. Failed requests are
 * billed too, so they count (without bytes).
 */
public class S3UsageInterceptor implements ExecutionInterceptor {

    private static final Set<String> WRITES = Set.of("PutObject", "UploadPart", "CopyObject", "UploadPartCopy",
            "CreateMultipartUpload", "CompleteMultipartUpload", "ListObjectsV2", "ListObjects", "ListParts",
            "ListMultipartUploads", "CreateBucket", "PutObjectTagging");
    private static final Set<String> DELETES = Set.of("DeleteObject", "DeleteObjects", "AbortMultipartUpload");

    private final UsageMeter meter;

    public S3UsageInterceptor(UsageMeter meter) {
        this.meter = meter;
    }

    @Override
    public void afterExecution(Context.AfterExecution context, ExecutionAttributes attributes) {
        String operation = attributes.getAttribute(SdkExecutionAttribute.OPERATION_NAME);
        UsageMetric metric = metric(operation);
        long bytes = 0;
        if (operation != null && (operation.equals("PutObject") || operation.equals("UploadPart"))) {
            bytes = length(context.httpRequest(), "x-amz-decoded-content-length", "Content-Length");
        } else if ("GetObject".equals(operation)) {
            bytes = length(context.httpResponse(), "Content-Length");
        }
        meter.record(metric, 1, bytes);
    }

    @Override
    public void onExecutionFailure(Context.FailedExecution context, ExecutionAttributes attributes) {
        meter.record(metric(attributes.getAttribute(SdkExecutionAttribute.OPERATION_NAME)), 1, 0);
    }

    static UsageMetric metric(String operation) {
        if (operation == null) {
            return UsageMetric.S3_READ;
        }
        if (WRITES.contains(operation)) {
            return UsageMetric.S3_WRITE;
        }
        return DELETES.contains(operation) ? UsageMetric.S3_DELETE : UsageMetric.S3_READ;
    }

    private static long length(SdkHttpHeaders headers, String... names) {
        for (String name : names) {
            var value = headers.firstMatchingHeader(name);
            if (value.isPresent()) {
                try {
                    return Long.parseLong(value.get().strip());
                } catch (NumberFormatException ignored) {
                    // try the next header
                }
            }
        }
        return 0;
    }
}
