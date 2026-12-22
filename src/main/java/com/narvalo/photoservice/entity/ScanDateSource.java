package com.narvalo.photoservice.entity;

/**
 * Where a scanned file's date came from, used as its capture time when the file has no date of its own: the file's
 * last-modified time (LOCAL and BROWSER scans), a modification time saved as an S3 object tag, a
 * {@code year=/month=/day=} folder, or the time the object was stored in S3.
 */
public enum ScanDateSource {
    FILE_MTIME, MTIME_TAG, FOLDER, STORED;

    /** How an imported item records it; only a folder date is coarser than a file time. */
    public TakenAtSource takenAtSource() {
        return this == FOLDER ? TakenAtSource.FOLDER : TakenAtSource.FILE_MTIME;
    }
}
