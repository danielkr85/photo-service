package com.narvalo.photoservice;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Full application against Testcontainers PostgreSQL + MinIO. Every integration test uses exactly this so they
 * share one Spring context (and one pair of containers). The background poller is off: tests run queued jobs
 * deterministically with {@code ProcessingWorker.drain()}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "app.processing.enabled=false",
        "app.processing.import-root=${java.io.tmpdir}/photo-service-import-test"})
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
public @interface IntegrationTest {
}
