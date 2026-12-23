package com.narvalo.photoservice.storage;

import com.narvalo.photoservice.usage.S3UsageInterceptor;
import com.narvalo.photoservice.usage.UsageMeter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.Clock;

@Slf4j
@Configuration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageConfig {

    @Bean(destroyMethod = "close")
    public S3Client s3Client(StorageProperties properties, UsageMeter usageMeter) {
        var builder = S3Client.builder()
                .overrideConfiguration(c -> c.addExecutionInterceptor(new S3UsageInterceptor(usageMeter)))
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .forcePathStyle(properties.pathStyle());
        if (properties.endpointUri() != null) {
            builder.endpointOverride(properties.endpointUri());
        }
        S3Client client = builder.build();
        if (properties.createBucket()) {
            ensureBucket(client, properties.bucket());
        }
        return client;
    }

    @Bean(destroyMethod = "close")
    public S3Presigner s3Presigner(StorageProperties properties) {
        var builder = S3Presigner.builder()
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(properties.pathStyle()).build());
        if (properties.publicEndpointUri() != null) {
            builder.endpointOverride(properties.publicEndpointUri());
        }
        return builder.build();
    }

    @Bean
    public ObjectStorage objectStorage(S3Client client, S3Presigner presigner, StorageProperties properties,
            Clock clock) {
        return new S3ObjectStorage(client, presigner, properties, clock);
    }

    private static AwsCredentialsProvider credentials(StorageProperties properties) {
        return properties.hasStaticCredentials()
                ? StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()))
                : DefaultCredentialsProvider.builder().build();
    }

    private static void ensureBucket(S3Client client, String bucket) {
        try {
            client.headBucket(b -> b.bucket(bucket));
        } catch (NoSuchBucketException e) {
            try {
                client.createBucket(b -> b.bucket(bucket));
                log.info("Created bucket {}", bucket);
            } catch (BucketAlreadyOwnedByYouException ignored) {
                // created concurrently
            }
        }
    }
}
