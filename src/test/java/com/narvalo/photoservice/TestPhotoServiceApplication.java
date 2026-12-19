package com.narvalo.photoservice;

import org.springframework.boot.SpringApplication;

/** Runs the app against a Testcontainers PostgreSQL: {@code ./mvnw spring-boot:test-run} (profile local). */
public class TestPhotoServiceApplication {

    public static void main(String[] args) {
        SpringApplication.from(PhotoServiceApplication::main)
                .with(TestcontainersConfiguration.class)
                .withAdditionalProfiles("local")
                .run(args);
    }
}
