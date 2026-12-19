package com.narvalo.photoservice.processing;

/** The file can't be processed with the available tools; retrying won't help. */
public class UnsupportedMediaException extends Exception {

    public UnsupportedMediaException(String message) {
        super(message);
    }
}
