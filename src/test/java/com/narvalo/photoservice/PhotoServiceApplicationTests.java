package com.narvalo.photoservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** The context starts and every Flyway migration applies and matches the entities (ddl-auto=validate). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
class PhotoServiceApplicationTests {

    @Test
    void contextLoads() {
    }
}
