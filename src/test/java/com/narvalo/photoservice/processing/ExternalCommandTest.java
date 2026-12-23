package com.narvalo.photoservice.processing;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalCommandTest {

    private static final String JAVA = ProcessHandle.current().info().command().orElse("java");

    @Test
    void standardErrorIsKeptApartFromOutput() throws Exception {
        // "java -version" writes only to standard error.
        ExternalCommand.Result result = ExternalCommand.run(List.of(JAVA, "-version"), Duration.ofSeconds(30));

        assertThat(result.ok()).isTrue();
        assertThat(result.output()).isEmpty();
        assertThat(result.errors()).contains("version");
        assertThat(result.summary()).contains("version");
        assertThat(result.detail()).startsWith("$ " + JAVA + " -version\nexit code 0\n");
    }

    @Test
    void detailKeepsTheEndOfLongMessages() {
        String messages = "x".repeat(5000) + "THE END";
        ExternalCommand.Result result = new ExternalCommand.Result(List.of("tool"), 2, "", messages);

        assertThat(result.detail()).endsWith("THE END").contains("exit code 2").hasSizeLessThan(4100);
        assertThat(result.summary()).endsWith("THE END").hasSizeLessThan(410);
    }
}
