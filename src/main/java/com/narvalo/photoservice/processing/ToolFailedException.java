package com.narvalo.photoservice.processing;

import java.io.IOException;

/**
 * A command-line tool failed or timed out in a way that may pass on another try (retryable). {@link #detail()}
 * holds the command, its exit code and the end of its messages.
 */
public class ToolFailedException extends IOException {

    private final String detail;

    public ToolFailedException(String message, String detail) {
        super(message);
        this.detail = detail;
    }

    public String detail() {
        return detail;
    }
}
