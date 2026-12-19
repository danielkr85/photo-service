package com.narvalo.photoservice.entity;

/**
 * Where takenAt came from: the file's own metadata, the file's last-modified time, the upload time, or the owner
 * set it by hand.
 */
public enum TakenAtSource {
    EXIF, FILE_MTIME, UPLOAD, MANUAL
}
