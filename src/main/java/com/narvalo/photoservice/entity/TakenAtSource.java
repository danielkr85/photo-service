package com.narvalo.photoservice.entity;

/**
 * Where takenAt came from: the file's own metadata, the file's last-modified time, the day of the
 * {@code year=/month=/day=} folder it was imported from, Google Photos (a Takeout import), the upload time, or the owner set it by hand.
 */
public enum TakenAtSource {
    EXIF, FILE_MTIME, FOLDER, TAKEOUT, UPLOAD, MANUAL
}
