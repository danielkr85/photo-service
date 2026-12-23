package com.narvalo.photoservice.entity;

/**
 * Processing job kinds. PROCESS: extract metadata and build derivatives for a new original. IMPORT: copy a scan item
 * into the bucket, then PROCESS. CLIP: add the hover preview to a video already in the library (never changes the
 * item itself, even when it fails).
 */
public enum JobKind {
    PROCESS, IMPORT, CLIP
}
