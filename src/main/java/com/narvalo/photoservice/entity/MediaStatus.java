package com.narvalo.photoservice.entity;

/** UPLOADING until the browser completes the upload; PROCESSING until derivatives exist; READY is browsable; FAILED keeps the original but has no derivatives. */
public enum MediaStatus {
    UPLOADING, PROCESSING, READY, FAILED
}
