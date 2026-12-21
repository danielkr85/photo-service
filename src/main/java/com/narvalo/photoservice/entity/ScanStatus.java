package com.narvalo.photoservice.entity;

/** Lifecycle of a scan. BROWSER scans stay RUNNING until the browser says it has sent everything. */
public enum ScanStatus {
    RUNNING, COMPLETED, FAILED, CANCELLED
}
