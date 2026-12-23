package com.narvalo.photoservice.processing;

/**
 * The file can't be processed with the available tools; retrying won't help. The message is shown to users;
 * {@link #detail()} (a tool's own output, for instance) only to admins looking into the failure.
 */
public class UnsupportedMediaException extends Exception {

    private final String detail;

    public UnsupportedMediaException(String message) {
        this(message, null);
    }

    public UnsupportedMediaException(String message, String detail) {
        super(message);
        this.detail = detail;
    }

    public String detail() {
        return detail;
    }
}
