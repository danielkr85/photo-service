package com.narvalo.photoservice.entity;

/**
 * Where a scanned file's date came from, used as its capture time when the file has no date of its own: the file's
 * last-modified time (LOCAL and BROWSER scans), a modification time saved as an S3 object tag, a
 * {@code year=/month=/day=} folder, the time the object was stored in S3, or what Google Photos had (Takeout).
 */
public enum ScanDateSource {
    FILE_MTIME, MTIME_TAG, FOLDER, STORED, TAKEOUT;

    /** How an imported item records it; the kinds of file times are not told apart there. */
    public TakenAtSource takenAtSource() {
        return switch (this) {
            case FOLDER -> TakenAtSource.FOLDER;
            case TAKEOUT -> TakenAtSource.TAKEOUT;
            case FILE_MTIME, MTIME_TAG, STORED -> TakenAtSource.FILE_MTIME;
        };
    }
}
