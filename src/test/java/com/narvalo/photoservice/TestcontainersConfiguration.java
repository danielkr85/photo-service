package com.narvalo.photoservice;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * A throwaway PostgreSQL (same major as photo-database) for integration tests and for {@code ./mvnw
 * spring-boot:test-run}. Flyway migrates it on startup, exactly as in production.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("docker.io/library/postgres:18-alpine")
                .asCompatibleSubstituteFor("postgres"));
    }
}
