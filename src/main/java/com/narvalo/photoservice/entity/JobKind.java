package com.narvalo.photoservice.entity;

/** Processing job kinds. PROCESS: extract metadata and build derivatives for a new original. IMPORT: copy a scan item into the bucket, then PROCESS. */
public enum JobKind {
    PROCESS, IMPORT
}
