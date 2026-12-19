package com.narvalo.photoservice;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Throwaway PostgreSQL (same major as photo-database) and MinIO (standing in for S3) for integration tests and for
 * {@code ./mvnw spring-boot:test-run}. Flyway migrates the database on startup, exactly as in production; the
 * bucket is created on startup.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String BUCKET = "photos-test";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("docker.io/library/postgres:18-alpine")
                .asCompatibleSubstituteFor("postgres"));
    }

    @Bean
    MinIOContainer minioContainer() {
        // MinIO no longer publishes images on Docker Hub or Quay; Chainguard builds the current release.
        return new MinIOContainer(DockerImageName.parse("cgr.dev/chainguard/minio:latest")
                .asCompatibleSubstituteFor("minio/minio"));
    }

    @Bean
    DynamicPropertyRegistrar minioProperties(MinIOContainer minio) {
        return registry -> {
            registry.add("app.storage.bucket", () -> BUCKET);
            registry.add("app.storage.endpoint", minio::getS3URL);
            registry.add("app.storage.path-style", () -> "true");
            registry.add("app.storage.access-key", minio::getUserName);
            registry.add("app.storage.secret-key", minio::getPassword);
            registry.add("app.storage.create-bucket", () -> "true");
        };
    }
}
