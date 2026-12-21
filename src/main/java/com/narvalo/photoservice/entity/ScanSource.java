package com.narvalo.photoservice.entity;

/** Where a scan reads files: a folder mounted on the server, the admin's computer (hashed in the browser), or an S3 bucket/prefix. */
public enum ScanSource {
    LOCAL, BROWSER, S3
}
