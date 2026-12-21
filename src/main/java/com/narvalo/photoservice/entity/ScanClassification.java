package com.narvalo.photoservice.entity;

/** What a scanned file is: not in the library yet; already in it (same SHA-256); a copy of an earlier file in the same scan; not a photo or video we accept; unreadable. */
public enum ScanClassification {
    NEW, IN_LIBRARY, DUPLICATE_IN_SCAN, UNSUPPORTED, ERROR
}
