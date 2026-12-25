package com.narvalo.photoservice.entity;

/**
 * Processing job kinds. PROCESS: extract metadata and build derivatives for a new original. IMPORT: copy a scan item
 * into the bucket, then PROCESS. CLIP: add the hover preview to a video already in the library. PLAYBACK: add a copy
 * without metadata to a video in an album, so its viewers never get the original file.
 */
public enum JobKind {
    PROCESS, IMPORT, CLIP, PLAYBACK;

    /** False for jobs that work beside a ready item and leave it as it is, even when they fail. */
    public boolean changesItem() {
        return this == PROCESS || this == IMPORT;
    }
}
