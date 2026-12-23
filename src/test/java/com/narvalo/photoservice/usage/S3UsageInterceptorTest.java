package com.narvalo.photoservice.usage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class S3UsageInterceptorTest {

    @Test
    void operationsAreCountedByBillingClass() {
        assertThat(S3UsageInterceptor.metric("PutObject")).isEqualTo(UsageMetric.S3_WRITE);
        assertThat(S3UsageInterceptor.metric("CopyObject")).isEqualTo(UsageMetric.S3_WRITE);
        assertThat(S3UsageInterceptor.metric("ListObjectsV2")).isEqualTo(UsageMetric.S3_WRITE);
        assertThat(S3UsageInterceptor.metric("GetObject")).isEqualTo(UsageMetric.S3_READ);
        assertThat(S3UsageInterceptor.metric("HeadObject")).isEqualTo(UsageMetric.S3_READ);
        assertThat(S3UsageInterceptor.metric("GetObjectTagging")).isEqualTo(UsageMetric.S3_READ);
        assertThat(S3UsageInterceptor.metric("DeleteObject")).isEqualTo(UsageMetric.S3_DELETE);
        assertThat(S3UsageInterceptor.metric(null)).isEqualTo(UsageMetric.S3_READ);
    }
}
