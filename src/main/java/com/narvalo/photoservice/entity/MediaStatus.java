package com.narvalo.photoservice.entity;

/** UPLOADING until the browser completes the upload; IMPORTING until a scan import has copied the original into the bucket; PROCESSING until derivatives exist; READY is browsable; FAILED keeps the original but has no derivatives. */
public enum MediaStatus {
    UPLOADING, IMPORTING, PROCESSING, READY, FAILED
}
